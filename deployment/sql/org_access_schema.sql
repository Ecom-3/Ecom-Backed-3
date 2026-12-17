-- Schema-only bootstrap for Org-access. Includes role/permission reference data,
-- but deliberately creates no administrator, staff, or customer accounts.
CREATE DATABASE IF NOT EXISTS `users_roles` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `users_roles`;

CREATE TABLE IF NOT EXISTS users (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(190) NOT NULL,
  email VARCHAR(255) NOT NULL,
  password_hash VARCHAR(255) NULL,
  oauth_subject VARCHAR(255) NULL,
  display_name VARCHAR(180) NULL,
  mobile VARCHAR(30) NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'Active',
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  locked BOOLEAN NOT NULL DEFAULT FALSE,
  vehicle_type VARCHAR(40) NULL,
  vehicle_number VARCHAR(40) NULL,
  licence_number VARCHAR(60) NULL,
  address VARCHAR(700) NULL,
  emergency_contact VARCHAR(30) NULL,
  delivery_latitude DOUBLE NULL,
  delivery_longitude DOUBLE NULL,
  delivery_location_updated_at TIMESTAMP NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  email_verified BOOLEAN NOT NULL DEFAULT TRUE,
  token_version BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_users_username (username),
  UNIQUE KEY uk_users_email (email),
  UNIQUE KEY uk_users_oauth_subject (oauth_subject)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS roles (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(80) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS permissions (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  code VARCHAR(120) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS role_permissions (
  role_id BIGINT NOT NULL,
  permission_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, permission_id),
  CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles(id),
  CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id) REFERENCES permissions(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS user_roles (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id),
  CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS memberships (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  organization_id VARCHAR(100) NULL,
  location_id VARCHAR(100) NULL,
  store_id VARCHAR(100) NULL,
  store_name VARCHAR(180) NULL,
  store_location VARCHAR(160) NULL,
  store_address VARCHAR(700) NULL,
  latitude DOUBLE NULL,
  longitude DOUBLE NULL,
  provider VARCHAR(40) NULL,
  provider_place_id VARCHAR(120) NULL,
  provider_osm_type VARCHAR(20) NULL,
  provider_osm_id VARCHAR(40) NULL,
  location_accuracy_meters DOUBLE NULL,
  assigned_by VARCHAR(190) NULL,
  CONSTRAINT fk_memberships_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT fk_memberships_role FOREIGN KEY (role_id) REFERENCES roles(id),
  KEY idx_memberships_user (user_id),
  KEY idx_memberships_role (role_id),
  KEY idx_memberships_store (store_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS audit_logs (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  actor VARCHAR(190) NOT NULL,
  action VARCHAR(80) NOT NULL,
  target VARCHAR(255) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  KEY idx_audit_logs_created (created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customers (
  id BINARY(16) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL UNIQUE,
  full_name VARCHAR(120) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT fk_customer_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customer_contact_claims (
  contact VARCHAR(320) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  CONSTRAINT fk_customer_contact_claim_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customer_otp (
  id CHAR(36) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  purpose VARCHAR(20) NOT NULL,
  code_hash VARCHAR(255) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  sent_at TIMESTAMP(6) NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  consumed BOOLEAN NOT NULL DEFAULT FALSE,
  reset_hash VARCHAR(255) NULL,
  reset_expires_at TIMESTAMP(6) NULL,
  CONSTRAINT fk_customer_otp_user FOREIGN KEY (user_id) REFERENCES users(id),
  KEY idx_otp_user_purpose (user_id, purpose, sent_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS auth_rate_limits (
  rate_key VARCHAR(255) NOT NULL PRIMARY KEY,
  window_start TIMESTAMP(6) NOT NULL,
  attempts INT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS revoked_tokens (
  token_hash CHAR(64) NOT NULL PRIMARY KEY,
  expires_at TIMESTAMP(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS pending_signups (
  id CHAR(36) NOT NULL PRIMARY KEY,
  email VARCHAR(255) NOT NULL,
  mobile VARCHAR(30) NOT NULL,
  full_name VARCHAR(120) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  code_hash VARCHAR(255) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  sent_at TIMESTAMP(6) NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_pending_signups_email (email)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS app_customers (
  user_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  id BINARY(16) NOT NULL UNIQUE,
  username VARCHAR(190) NOT NULL UNIQUE,
  email VARCHAR(255) NOT NULL UNIQUE,
  mobile VARCHAR(30) NULL,
  full_name VARCHAR(120) NOT NULL,
  password_hash VARCHAR(255) NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  locked BOOLEAN NOT NULL DEFAULT FALSE,
  email_verified BOOLEAN NOT NULL DEFAULT TRUE,
  token_version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS app_customer_otp (
  id CHAR(36) NOT NULL PRIMARY KEY,
  user_id BIGINT NOT NULL,
  purpose VARCHAR(20) NOT NULL,
  code_hash VARCHAR(255) NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  sent_at TIMESTAMP(6) NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  consumed BOOLEAN NOT NULL DEFAULT FALSE,
  reset_hash VARCHAR(255) NULL,
  reset_expires_at TIMESTAMP(6) NULL,
  CONSTRAINT fk_app_customer_otp_user FOREIGN KEY (user_id) REFERENCES app_customers(user_id),
  KEY idx_app_otp_user_purpose (user_id, purpose, sent_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS app_customer_contacts (
  contact VARCHAR(320) NOT NULL PRIMARY KEY,
  customer_user_id BIGINT NOT NULL,
  CONSTRAINT fk_app_customer_contact_user FOREIGN KEY (customer_user_id) REFERENCES app_customers(user_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS delivery_verifications (
  order_id VARCHAR(36) NOT NULL PRIMARY KEY,
  partner_id BIGINT NOT NULL,
  code_hash VARCHAR(255) NOT NULL,
  issued_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at TIMESTAMP NOT NULL,
  attempts INT NOT NULL DEFAULT 0,
  consumed BOOLEAN NOT NULL DEFAULT FALSE,
  CONSTRAINT fk_delivery_verification_partner FOREIGN KEY (partner_id) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS customer_support_tickets (
  id BINARY(16) NOT NULL PRIMARY KEY,
  customer_id BINARY(16) NOT NULL,
  message VARCHAR(4000) NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT fk_support_ticket_customer FOREIGN KEY (customer_id) REFERENCES app_customers(id),
  KEY idx_support_ticket_customer_created (customer_id, created_at)
) ENGINE=InnoDB;

-- Required RBAC reference data only; no credentials/accounts are provisioned.
INSERT IGNORE INTO roles (name) VALUES
  ('SUPER_ADMIN'), ('GLOBAL_ADMIN'), ('LOCATION_ADMIN'),
  ('STORE_MANAGER'), ('DELIVERY_PARTNER'), ('CUSTOMER');
INSERT IGNORE INTO permissions (code) VALUES
  ('USER_READ'), ('USER_WRITE'), ('ROLE_READ'), ('ROLE_WRITE'),
  ('ORDER_READ'), ('ORDER_WRITE'), ('DELIVERY_UPDATE');
INSERT IGNORE INTO role_permissions (role_id, permission_id)
  SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
  WHERE r.name IN ('SUPER_ADMIN', 'GLOBAL_ADMIN');
INSERT IGNORE INTO role_permissions (role_id, permission_id)
  SELECT r.id, p.id FROM roles r JOIN permissions p
  ON p.code IN ('USER_READ', 'ORDER_READ', 'ORDER_WRITE')
  WHERE r.name = 'LOCATION_ADMIN';
INSERT IGNORE INTO role_permissions (role_id, permission_id)
  SELECT r.id, p.id FROM roles r JOIN permissions p
  ON p.code IN ('ORDER_READ', 'ORDER_WRITE') WHERE r.name = 'STORE_MANAGER';
INSERT IGNORE INTO role_permissions (role_id, permission_id)
  SELECT r.id, p.id FROM roles r JOIN permissions p
  ON p.code IN ('ORDER_READ', 'DELIVERY_UPDATE') WHERE r.name = 'DELIVERY_PARTNER';
INSERT IGNORE INTO role_permissions (role_id, permission_id)
  SELECT r.id, p.id FROM roles r JOIN permissions p
  ON p.code IN ('ORDER_READ', 'ORDER_WRITE') WHERE r.name = 'CUSTOMER';
