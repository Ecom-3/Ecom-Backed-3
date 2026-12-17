-- Additive, idempotent schema bootstrap for inventory-service.
-- Mirrors the V1 and V6 structures; deliberately contains no inventory stock rows.

USE `inventory-service`;

CREATE TABLE IF NOT EXISTS inventories (
  id BINARY(16) NOT NULL PRIMARY KEY,
  product_id BINARY(16) NOT NULL,
  variant_id BINARY(16),
  variant_key BINARY(16) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  available_quantity INT NOT NULL DEFAULT 0,
  reserved_quantity INT NOT NULL DEFAULT 0,
  reorder_level INT NOT NULL DEFAULT 0,
  status VARCHAR(20) NOT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_inventories_lookup UNIQUE (product_id, variant_key, store_id),
  CONSTRAINT chk_inventory_available_non_negative CHECK (available_quantity >= 0),
  CONSTRAINT chk_inventory_reserved_non_negative CHECK (reserved_quantity >= 0),
  CONSTRAINT chk_inventory_reorder_non_negative CHECK (reorder_level >= 0),
  INDEX idx_inventories_product_variant_store (product_id, variant_id, store_id),
  INDEX idx_inventories_store_status (store_id, status),
  INDEX idx_inventories_reorder (status, available_quantity, reorder_level)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS stock_movements (
  id BINARY(16) NOT NULL PRIMARY KEY,
  inventory_id BINARY(16) NOT NULL,
  quantity INT NOT NULL,
  movement_type VARCHAR(20) NOT NULL,
  reason VARCHAR(500) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT fk_stock_movements_inventory FOREIGN KEY (inventory_id) REFERENCES inventories(id),
  CONSTRAINT chk_stock_movements_quantity_positive CHECK (quantity > 0),
  INDEX idx_stock_movements_inventory_created (inventory_id, created_at),
  INDEX idx_stock_movements_type_created (movement_type, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS checkout_reservation_lock (
  id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT IGNORE INTO checkout_reservation_lock (id) VALUES (1);

CREATE TABLE IF NOT EXISTS checkout_reservations (
  child_id VARCHAR(36) NOT NULL PRIMARY KEY,
  checkout_id VARCHAR(36) NOT NULL,
  customer_id VARCHAR(36) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  state VARCHAR(24) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS checkout_reservation_lines (
  child_id VARCHAR(36) NOT NULL,
  inventory_id BINARY(16) NOT NULL,
  quantity INT NOT NULL,
  PRIMARY KEY (child_id, inventory_id),
  CONSTRAINT fk_reservation_line_child FOREIGN KEY (child_id) REFERENCES checkout_reservations(child_id),
  CONSTRAINT fk_reservation_line_inventory FOREIGN KEY (inventory_id) REFERENCES inventories(id),
  CONSTRAINT chk_reservation_quantity CHECK (quantity > 0)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS checkout_reservation_audit (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  child_id VARCHAR(36) NOT NULL,
  previous_state VARCHAR(24),
  next_state VARCHAR(24) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_reservation_audit_child FOREIGN KEY (child_id) REFERENCES checkout_reservations(child_id)
) ENGINE=InnoDB;
