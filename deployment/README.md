# Native Windows deployment

This deploy path builds Spring Boot executable jars and a static Vite frontend. It does not use Docker. The application services bind to loopback; use the existing Caddy server to serve the static frontend and proxy the gateway. Expose only Caddy's HTTP/HTTPS ports publicly.

## Requirements

- Windows Server with Java 21, Maven, Node.js/npm, and MySQL installed.
- A MySQL application user that can connect to the provisioned Ecom schemas.
- A hostname configured in Caddy.
- Production schemas and approved business data provisioned before starting the services. Do not import local/demo database dumps as production data. Runtime Flyway is disabled and Hibernate validates schemas.

## Build a release

From the `Ecom-Backed-2` repository root, run:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\deployment\Build-Release.ps1
```

The script builds and tests `http-sync` and each backend service, runs the frontend production build, and stages a timestamped release under `deployment/releases`. It excludes `.env` and other credentials. Maven needs access to its dependency repository on the first build.

For a separate API hostname, pass it at frontend build time, for example `-FrontendApiBaseUrl https://api.shop.example.com`. For the included same-origin reverse-proxy setup, leave it empty.

## Configure and start

1. Copy the release folder to the target server.
2. Copy `.env.example` to `.env` next to `Start-Release.ps1`; set `FRONTEND_ALLOWED_ORIGINS` and `PUBLIC_SITE_URL` to the exact deployed HTTPS site origin (the public site origin must be included in the allowed origins), and fill in unique production secrets, the database connection, and `SMTP_PASSWORD` with the ZeptoMail SMTP token. `SMTP_USERNAME` defaults to `emailapikey`. Do not commit or put this file in the web root.
3. Back up each database and rehearse schema changes on a restored copy. Review the exact unapplied SQL in `database/<service>` before running it: this repository includes demo seed, cleanup, and backfill migrations, so do not blindly execute every file against a populated production database. Apply only changes appropriate to that database, in version order. Runtime Flyway is disabled. The Linux launcher bootstraps idempotent Org-access, customer-profile, catalog, cart, inventory, notification, fulfillment, payment, and order schemas using reviewed SQL in `deployment/sql`; it adds no default accounts, customer profiles/addresses, catalog products/stores, inventory quantities, sample notifications, payments, transactions, orders, or shipments. Org-access receives only the required RBAC reference roles and permissions. The notification bootstrap includes active Ahaara order/payment email defaults. Use a MySQL account with database-creation permission for missing service schemas and DDL permission on those schemas; use a dedicated least-privilege account for production. Import reviewed production catalog records separately after creating the empty catalog schema.
4. Run `powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-Release.ps1` from the release folder. The launcher validates required settings, checks MySQL and SMTP network reachability, waits for each service health endpoint, and records logs/PIDs in the release folder. A network check cannot verify SMTP authentication or the sender’s provider-side verification; send a real test email before opening the site to customers.
5. Configure the existing Caddy site to serve the `frontend` directory, proxy the API prefixes to `http://127.0.0.1:58082`, and serve `/uploads/banners/*` from the persistent banner directory described below. Preserve SPA fallback to `index.html` and set long lived immutable caching for versioned WebP banner files. Keep Caddy configuration and TLS management on the server.
6. Configure HTTPS on the web server, then verify sign-in, customer OTP/order email delivery, catalog, checkout, and order flows.

`VITE_API_BASE_URL` should normally remain blank because the frontend uses relative service paths and the reverse proxy sends those paths to the gateway. The frontend uses OpenStreetMap tiles and Nominatim address lookup; follow their usage policies and use a hosted provider if production traffic exceeds public-service limits.

## Stop and operations

Run `powershell -NoProfile -ExecutionPolicy Bypass -File .\Stop-Release.ps1`. For unattended operation, configure Windows Task Scheduler to start `Start-Release.ps1` at boot under a dedicated service account, with a restart-on-failure policy. Keep the private `.env`, logs, database backups, and releases outside the public web root. The `Ecom-Alerts` legacy service is not included in this core release.

Before public traffic, validate that all schemas match the current service model, production secrets have replaced placeholders, SMTP is configured, live Razorpay credentials and webhook are set if online payments are enabled, TLS is active, and only the reverse proxy is reachable from the internet.

## Banner image migration and storage

The banner upload API is `POST /api/v1/banners/images` (multipart fields `file` and `variant=desktop|mobile`). It requires a current banner-admin JWT. JPEG, PNG, and WebP uploads up to 8 MB are resized and encoded as versioned WebP files. Desktop output is bounded to 1920×800 and mobile output to 960×1200. Banner JSON stores only `/uploads/banners/<hash>-<variant>.webp` paths. Public active banner lists are cached for 60 seconds; authenticated and administrative lists are private/no-store.

Create `C:/ecom/shared/uploads/banners/` and grant the catalog service account write access and the Caddy service account read access. Set `BANNER_STORAGE_DIR` in the private environment file to that same persistent directory. Keep it outside release folders and include it in regular backups. Configure Caddy to serve `/uploads/banners/` from this directory with the WebP MIME type, ETag, and one-year immutable caching for versioned image names. The application release does not replace the server's Caddy configuration.

Existing Base64 rows are preserved until explicitly migrated. Pause banner edits for the migration window. First create the verified backup, then upload/verify converted images, then update database records:

```powershell
$backup = "C:\ecom\private\banner-base64-$(Get-Date -Format yyyyMMdd-HHmmss).json"
python .\migrate-banner-data-uris.py --action export --env-file .env --backup $backup
$env:BANNER_MIGRATION_JWT = '<current banner-admin access token>'
python .\migrate-banner-data-uris.py --action apply --env-file .env --backup $backup --catalog-url http://localhost:58089 --public-base-url https://ahaara.co
```

The apply action verifies the backup checksum, confirms database rows still match it, uploads every legacy image, checks each public response is WebP, and only then updates rows in one database transaction. It retains the backup. If a rollback is needed, use the same backup with `--action rollback`; this restores the original values. Store the backup privately because it contains the original image data. Do not deploy banner rows until the apply step reports success and `SELECT COUNT(*) FROM banners WHERE image_url LIKE 'data:image/%' OR mobile_image_url LIKE 'data:image/%'` returns zero. The `MEDIUMTEXT` columns remain unchanged during this rollout to preserve the verified rollback path; request validation rejects new Base64 values. Narrowing those columns can be a separate schema change after the rollback window closes.

For local Vite development, `/uploads/banners` proxies to catalog-service port 58089. If that port differs, set `VITE_CATALOG_MEDIA_URL` before starting Vite.
