#!/usr/bin/env python3
"""Backup, convert, verify, and safely update legacy Base64 banner rows."""
import argparse
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

DATA_URI = re.compile(r"^data:image/(jpeg|jpg|png|webp)(?:;[^,]*)?;base64,([A-Za-z0-9+/=]+)$", re.I)
IMAGE_PATH = re.compile(r"^/uploads/banners/[a-f0-9]{24}-(desktop|mobile)\.webp$")


def read_env(path):
    values = {}
    for raw in Path(path).read_text(encoding="utf-8-sig").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        values[key.strip()] = value
    return values


def mysql(args, env, sql):
    mysql_env = os.environ.copy()
    mysql_env["MYSQL_PWD"] = env.get("MYSQL_PASSWORD", "")
    command = [args.mysql, "--batch", "--raw", "--skip-column-names",
               "--host", env.get("MYSQL_HOST", "localhost"),
               "--port", env.get("MYSQL_PORT", "3306"),
               "--user", env.get("MYSQL_USERNAME", "root"), env.get("MYSQL_DB", "catalog_service")]
    result = subprocess.run(command, input=sql, text=True, capture_output=True, env=mysql_env)
    if result.returncode:
        raise RuntimeError("MySQL command failed. Check the database service, credentials, and mysql client.")
    return result.stdout


def read_rows(args, env):
    sql = "SELECT id, image_url, IF(mobile_image_url IS NULL, '__AHAARA_SQL_NULL__', mobile_image_url) FROM banners WHERE image_url LIKE 'data:image/%' OR mobile_image_url LIKE 'data:image/%' ORDER BY id;"
    rows = []
    for line in mysql(args, env, sql).splitlines():
        parts = line.split("\t", 2)
        if len(parts) != 3:
            raise RuntimeError("Unexpected banner row format; no database changes were made.")
        rows.append({"id": parts[0], "imageUrl": parts[1], "mobileImageUrl": None if parts[2] == "__AHAARA_SQL_NULL__" else parts[2]})
    return rows


def write_backup(path, rows):
    checksum_path = path.with_suffix(path.suffix + ".sha256")
    if path.exists() or checksum_path.exists():
        raise RuntimeError("Backup path already exists. Choose a new path so an earlier rollback backup is not overwritten.")
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = json.dumps({"format": 1, "rows": rows}, ensure_ascii=False, separators=(",", ":"))
    path.write_text(payload, encoding="utf-8")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    checksum_path.write_text(digest + "\n", encoding="ascii")
    verify_backup(path)
    return digest


def verify_backup(path):
    raw = path.read_bytes()
    expected = path.with_suffix(path.suffix + ".sha256").read_text(encoding="ascii").strip()
    if hashlib.sha256(raw).hexdigest() != expected:
        raise RuntimeError("Backup checksum verification failed; no database changes were made.")
    payload = json.loads(raw)
    if payload.get("format") != 1 or not isinstance(payload.get("rows"), list):
        raise RuntimeError("Backup file format is invalid; no database changes were made.")
    return payload["rows"]


def parse_data_uri(value):
    match = DATA_URI.fullmatch(value)
    if not match:
        raise RuntimeError("A Base64 banner uses an unsupported or invalid data URI; no database changes were made.")
    try:
        data = base64.b64decode(match.group(2), validate=True)
    except ValueError as error:
        raise RuntimeError("A Base64 banner is corrupt; no database changes were made.") from error
    if not data or len(data) > 8 * 1024 * 1024:
        raise RuntimeError("A source banner is empty or exceeds the 8 MB upload limit; no database changes were made.")
    return match.group(1).lower(), data


def upload_image(args, token, variant, source):
    mime, data = parse_data_uri(source)
    boundary = "----AhaaraBanner" + os.urandom(16).hex()
    filename = "banner." + ("jpg" if mime in ("jpg", "jpeg") else mime)
    body = bytearray()
    def field(name, value):
        body.extend((f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n").encode())
    body.extend((f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{filename}\"\r\nContent-Type: image/{mime}\r\n\r\n").encode())
    body.extend(data)
    body.extend(b"\r\n")
    field("variant", variant)
    body.extend(f"--{boundary}--\r\n".encode())
    request = urllib.request.Request(args.catalog_url.rstrip("/") + "/api/v1/banners/images", data=bytes(body), method="POST", headers={
        "Authorization": "Bearer " + token,
        "Content-Type": "multipart/form-data; boundary=" + boundary,
        "Accept": "application/json",
    })
    try:
        with urllib.request.urlopen(request, timeout=90) as response:
            result = json.loads(response.read())
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as error:
        raise RuntimeError("Banner upload failed before the database was changed; backup is preserved.") from error
    image_path = result.get("path", "")
    if not IMAGE_PATH.fullmatch(image_path):
        raise RuntimeError("The image service returned an unexpected path; database was not changed.")
    public_url = args.public_base_url.rstrip("/") + image_path
    try:
        request = urllib.request.Request(public_url, method="GET", headers={"Accept": "image/webp"})
        with urllib.request.urlopen(request, timeout=30) as response:
            content_type = response.headers.get_content_type()
            image = response.read(8 * 1024 * 1024 + 1)
            if response.status != 200 or content_type != "image/webp" or len(image) > 8 * 1024 * 1024 or image[:4] != b"RIFF" or image[8:12] != b"WEBP":
                raise RuntimeError("The converted banner did not pass public URL, MIME type, or WebP verification.")
    except urllib.error.URLError as error:
        raise RuntimeError("Could not verify the uploaded image URL; database was not changed.") from error
    return image_path


def sql_quote(value):
    return "'" + value.replace("'", "''") + "'"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--action", choices=("export", "apply", "rollback"), required=True)
    parser.add_argument("--env-file", default=".env")
    parser.add_argument("--backup", required=True, help="Private JSON backup path; preserve it for rollback.")
    parser.add_argument("--mysql", default="mysql.exe" if os.name == "nt" else "mysql")
    parser.add_argument("--catalog-url", default="http://localhost:58089", help="Catalog service origin for authenticated uploads.")
    parser.add_argument("--public-base-url", default="http://localhost:58089", help="Origin used to verify /uploads/banners URLs.")
    args = parser.parse_args()
    backup = Path(args.backup).resolve()
    env = read_env(args.env_file)

    if args.action == "export":
        rows = read_rows(args, env)
        digest = write_backup(backup, rows)
        print(f"Verified backup written: {backup} ({len(rows)} banner rows; SHA-256 {digest})")
        print("No database records or image files were changed.")
        return

    backup_rows = verify_backup(backup)
    if not backup_rows:
        print("Backup contains no legacy Base64 banner rows; nothing to do.")
        return

    if args.action == "rollback":
        updates = []
        for row in backup_rows:
            updates.append("UPDATE banners SET image_url=" + sql_quote(row["imageUrl"]) + ", mobile_image_url=" + ("NULL" if row["mobileImageUrl"] is None else sql_quote(row["mobileImageUrl"])) + " WHERE id=" + sql_quote(row["id"]) + ";")
        mysql(args, env, "START TRANSACTION;\n" + "\n".join(updates) + "\nCOMMIT;\n")
        if read_rows(args, env) != backup_rows:
            raise RuntimeError("Rollback completed but verification did not match the backup exactly.")
        print("Original banner values restored from the checksum-verified backup. The backup was retained.")
        return

    current = read_rows(args, env)
    if current != backup_rows:
        raise RuntimeError("The database rows differ from the verified backup. Re-export before applying; database was not changed.")
    token = os.environ.get("BANNER_MIGRATION_JWT", "")
    if not token:
        raise RuntimeError("Set BANNER_MIGRATION_JWT to a current banner-admin access token. No database changes were made.")

    updates = []
    expected_rows = []
    for row in backup_rows:
        desktop = upload_image(args, token, "desktop", row["imageUrl"]) if row["imageUrl"].lower().startswith("data:image/") else row["imageUrl"]
        mobile = upload_image(args, token, "mobile", row["mobileImageUrl"]) if row["mobileImageUrl"] and row["mobileImageUrl"].lower().startswith("data:image/") else row["mobileImageUrl"]
        updates.append("UPDATE banners SET image_url=" + sql_quote(desktop) + ", mobile_image_url=" + ("NULL" if mobile is None else sql_quote(mobile)) + " WHERE id=" + sql_quote(row["id"]) + ";")
        expected_rows.append({"id": row["id"], "imageUrl": desktop, "mobileImageUrl": mobile})

    if read_rows(args, env) != backup_rows:
        raise RuntimeError("Banner rows changed during image conversion. No database updates were made; export a fresh backup and retry.")
    ids = ",".join(sql_quote(row["id"]) for row in expected_rows)
    sql = "START TRANSACTION;\n" + "\n".join(updates) + "\nSELECT COUNT(*) FROM banners WHERE image_url LIKE 'data:image/%' OR mobile_image_url LIKE 'data:image/%';\nCOMMIT;\n"
    sql += "SELECT id, image_url, IF(mobile_image_url IS NULL, '__AHAARA_SQL_NULL__', mobile_image_url) FROM banners WHERE id IN (" + ids + ") ORDER BY id;\n"
    output = mysql(args, env, sql).splitlines()
    expected_by_id = {row["id"]: row for row in expected_rows}
    actual_rows = {}
    for line in output[1:]:
        parts = line.split("\t", 2)
        if len(parts) == 3:
            actual_rows[parts[0]] = {"id": parts[0], "imageUrl": parts[1], "mobileImageUrl": None if parts[2] == "__AHAARA_SQL_NULL__" else parts[2]}
    if not output or output[0].strip() != "0" or actual_rows != expected_by_id:
        raise RuntimeError("Database verification did not confirm zero remaining data URIs. Restore with --action rollback if needed.")
    print(f"Migrated and verified {len(backup_rows)} banner rows. Backup retained at {backup}.")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)
