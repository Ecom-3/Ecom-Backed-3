-- Safe, additive provisioning for existing cart_service databases.
-- Keep aligned with cart-service/src/main/resources/db/migration/V4__durable_cart_operations.sql.
-- IF NOT EXISTS / INSERT IGNORE make this safe to rerun; existing rows are preserved.

CREATE TABLE IF NOT EXISTS cart_write_lock (
  id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT IGNORE INTO cart_write_lock (id) VALUES (1);

CREATE TABLE IF NOT EXISTS cart_mutation_requests (
  cart_id VARCHAR(36) NOT NULL,
  request_key VARCHAR(128) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (cart_id, request_key)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS cart_checkout_claims (
  cart_id VARCHAR(36) NOT NULL PRIMARY KEY,
  request_hash VARCHAR(64) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;
