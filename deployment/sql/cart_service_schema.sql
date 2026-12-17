-- Additive, idempotent schema bootstrap for cart-service.
-- Mirrors the production structure in the cart-service V1/V3/V4 migrations.
-- Contains no demo/sample rows; existing tables and rows are preserved.

USE cart_service;

CREATE TABLE IF NOT EXISTS carts (
  id BINARY(16) NOT NULL PRIMARY KEY,
  customer_id BINARY(16) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  status VARCHAR(20) NOT NULL,
  total_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  INDEX idx_carts_customer_store_status (customer_id, store_id, status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS cart_items (
  id BINARY(16) NOT NULL PRIMARY KEY,
  cart_id BINARY(16) NOT NULL,
  product_id BINARY(16) NOT NULL,
  variant_id BINARY(16),
  product_name VARCHAR(255) NOT NULL,
  quantity INT NOT NULL,
  unit_price DECIMAL(19,2) NOT NULL,
  total_price DECIMAL(19,2) NOT NULL,
  status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
  CONSTRAINT fk_cart_items_cart FOREIGN KEY (cart_id) REFERENCES carts(id) ON DELETE CASCADE,
  INDEX idx_cart_items_cart (cart_id),
  INDEX idx_cart_items_product_variant (cart_id, product_id, variant_id),
  INDEX idx_cart_items_cart_status (cart_id, status)
) ENGINE=InnoDB;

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
