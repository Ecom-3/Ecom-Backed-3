-- Reviewed, schema-only bootstrap for the current order-service model.
-- Safe to apply repeatedly: it creates missing objects and does not drop or seed business rows.
CREATE DATABASE IF NOT EXISTS `order-service` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `order-service`;

CREATE TABLE IF NOT EXISTS orders (
  id BINARY(16) NOT NULL PRIMARY KEY,
  customer_id BINARY(16) NOT NULL,
  cart_id BINARY(16) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  delivery_zone_id BIGINT NULL,
  calculated_distance_km DECIMAL(8,2) NULL,
  route_distance_meters BIGINT NULL,
  route_duration_seconds INT NULL,
  route_duration_minutes INT NULL,
  matched_zone_label VARCHAR(80) NULL,
  customer_latitude DECIMAL(10,7) NULL,
  customer_longitude DECIMAL(10,7) NULL,
  store_latitude DECIMAL(10,7) NULL,
  store_longitude DECIMAL(10,7) NULL,
  delivery_method VARCHAR(80) NULL,
  fulfillment_type VARCHAR(40) NULL,
  global_approval VARCHAR(40) NULL,
  global_assigned_store_id VARCHAR(100) NULL,
  global_assigned_at TIMESTAMP(6) NULL,
  delivery_charge DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  estimated_delivery_min INT NULL,
  estimated_delivery_max INT NULL,
  free_delivery_above DECIMAL(10,2) NULL,
  free_delivery_applied BOOLEAN NOT NULL DEFAULT FALSE,
  scheduled_delivery_date DATE NULL,
  scheduled_delivery_slot VARCHAR(80) NULL,
  pickup_details VARCHAR(1000) NULL,
  order_number VARCHAR(40) NOT NULL,
  status VARCHAR(30) NOT NULL,
  total_amount DECIMAL(19,2) NOT NULL,
  handling_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  coupon_code VARCHAR(64) NULL,
  discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  payment_status VARCHAR(30) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  UNIQUE KEY uk_orders_order_number (order_number),
  KEY idx_orders_customer_created (customer_id, created_at),
  KEY idx_orders_customer_status_created (customer_id, status, created_at),
  KEY idx_orders_cart (cart_id),
  KEY idx_orders_store (store_id),
  KEY idx_orders_store_status_created (store_id, status, created_at),
  KEY idx_orders_delivery_method (delivery_method),
  KEY idx_orders_fulfillment_type (fulfillment_type),
  KEY idx_orders_global_assigned_store (global_assigned_store_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_items (
  id BINARY(16) NOT NULL PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  product_id BINARY(16) NOT NULL,
  variant_id BINARY(16) NULL,
  product_name VARCHAR(255) NOT NULL,
  quantity INT NOT NULL,
  unit_price DECIMAL(19,2) NOT NULL,
  total_price DECIMAL(19,2) NOT NULL,
  CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
  KEY idx_order_items_order (order_id),
  KEY idx_order_items_product_variant (product_id, variant_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_addresses (
  id BINARY(16) NOT NULL PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  address_type VARCHAR(30) NOT NULL,
  address_line1 VARCHAR(255) NOT NULL,
  address_line2 VARCHAR(255) NULL,
  city VARCHAR(120) NOT NULL,
  state VARCHAR(120) NOT NULL,
  country VARCHAR(120) NOT NULL,
  postal_code VARCHAR(30) NOT NULL,
  recipient_name VARCHAR(180) NULL,
  recipient_phone VARCHAR(30) NULL,
  source_address_id VARCHAR(64) NULL,
  CONSTRAINT fk_order_addresses_order FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
  KEY idx_order_addresses_order (order_id),
  KEY idx_order_addresses_type (order_id, address_type)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_creation_requests (
  customer_id VARCHAR(36) NOT NULL,
  request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  order_id VARCHAR(36) NOT NULL,
  PRIMARY KEY (customer_id, request_key),
  UNIQUE KEY uk_order_creation_order (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS checkout_groups (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  customer_id VARCHAR(36) NOT NULL,
  request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  request_payload LONGTEXT NOT NULL,
  state VARCHAR(32) NOT NULL,
  handling_policy VARCHAR(32) NOT NULL,
  aggregate_total DECIMAL(19,2) NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_checkout_customer_key (customer_id, request_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS checkout_children (
  checkout_id VARCHAR(36) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  cart_id VARCHAR(36) NOT NULL,
  order_id VARCHAR(36) NULL,
  state VARCHAR(32) NOT NULL,
  handling_fee DECIMAL(19,2) NOT NULL,
  reservation_id VARCHAR(36) NOT NULL,
  PRIMARY KEY (checkout_id, store_id),
  UNIQUE KEY uk_checkout_cart (cart_id),
  UNIQUE KEY uk_checkout_child_order (order_id),
  UNIQUE KEY uk_checkout_reservation (reservation_id),
  CONSTRAINT fk_checkout_child_group FOREIGN KEY (checkout_id) REFERENCES checkout_groups(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS checkout_audit (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  checkout_id VARCHAR(36) NOT NULL,
  previous_state VARCHAR(32) NULL,
  next_state VARCHAR(32) NOT NULL,
  actor VARCHAR(36) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_checkout_audit_group FOREIGN KEY (checkout_id) REFERENCES checkout_groups(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS order_reviews (
  id BINARY(16) NOT NULL PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  customer_id BINARY(16) NOT NULL,
  product_id BINARY(16) NULL,
  product_name VARCHAR(255) NULL,
  rating TINYINT NOT NULL,
  comment VARCHAR(1000) NOT NULL,
  photo_urls JSON NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  admin_reply VARCHAR(1000) NULL,
  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,
  CONSTRAINT fk_order_reviews_order FOREIGN KEY (order_id) REFERENCES orders(id),
  CONSTRAINT uk_order_reviews_order_product UNIQUE (order_id, product_id),
  CONSTRAINT chk_order_reviews_rating CHECK (rating BETWEEN 1 AND 5),
  CONSTRAINT chk_order_reviews_status CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  KEY idx_order_reviews_product_status_created (product_id, status, created_at),
  KEY idx_order_reviews_customer_created (customer_id, created_at),
  KEY idx_order_reviews_status_created (status, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS sync_receiver_lock (
  id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
INSERT IGNORE INTO sync_receiver_lock (id) VALUES (1);

CREATE TABLE IF NOT EXISTS sync_inbox (
  source VARCHAR(64) NOT NULL,
  event_id VARCHAR(36) NOT NULL,
  body_hash VARCHAR(64) NOT NULL,
  received_at BIGINT NOT NULL,
  PRIMARY KEY (source, event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sync_outbox (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id VARCHAR(36) NOT NULL,
  target VARCHAR(64) NOT NULL,
  aggregate_id VARCHAR(128) NOT NULL,
  body LONGTEXT NOT NULL,
  state VARCHAR(16) NOT NULL,
  attempts INT NOT NULL,
  next_attempt BIGINT NOT NULL,
  lease_token VARCHAR(36) NULL,
  lease_until BIGINT NULL,
  last_error VARCHAR(128) NULL,
  UNIQUE KEY uk_sync_event_target (event_id, target),
  KEY sync_outbox_due (state, next_attempt),
  KEY sync_outbox_ordering (target, aggregate_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
