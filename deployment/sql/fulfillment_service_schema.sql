-- Additive, idempotent fulfillment-service schema bootstrap.
-- Mirrors current V1/V2/V4/V6/V7 structures; contains no demo orders/shipments.

USE `fulfillment-service`;

CREATE TABLE IF NOT EXISTS fulfillment_order_snapshots (
  order_id BINARY(16) NOT NULL PRIMARY KEY,
  customer_id BINARY(16) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  shipping_address_id BINARY(16),
  fulfillment_type VARCHAR(30) NOT NULL,
  cancelled TINYINT(1) NOT NULL DEFAULT 0,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT chk_fulfillment_order_snapshot_type CHECK (fulfillment_type IN ('SHIP_TO_HOME','STORE_PICKUP','GLOBAL','DIGITAL')),
  INDEX idx_fulfillment_order_snapshots_customer (customer_id),
  INDEX idx_fulfillment_order_snapshots_store (store_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS fulfillments (
  id BINARY(16) NOT NULL PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  customer_id BINARY(16) NOT NULL,
  store_id VARCHAR(100) NOT NULL,
  status VARCHAR(30) NOT NULL,
  fulfillment_type VARCHAR(30) NOT NULL,
  shipping_address_id BINARY(16),
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_fulfillments_order UNIQUE (order_id),
  CONSTRAINT chk_fulfillment_type CHECK (fulfillment_type IN ('SHIP_TO_HOME','STORE_PICKUP','GLOBAL','DIGITAL')),
  INDEX idx_fulfillments_customer_created (customer_id, created_at),
  INDEX idx_fulfillments_store_status (store_id, status),
  INDEX idx_fulfillments_status_created (status, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS shipments (
  id BINARY(16) NOT NULL PRIMARY KEY,
  fulfillment_id BINARY(16) NOT NULL,
  order_id BINARY(16) NOT NULL,
  carrier VARCHAR(80) NOT NULL,
  tracking_number VARCHAR(120) NOT NULL,
  delivery_partner_id VARCHAR(100),
  delivery_partner_name VARCHAR(180),
  delivery_partner_phone VARCHAR(40),
  delivery_partner_vehicle_number VARCHAR(40),
  delivery_assigned_at TIMESTAMP(6),
  status VARCHAR(30) NOT NULL,
  shipped_at TIMESTAMP(6),
  delivered_at TIMESTAMP(6),
  estimated_delivery_date DATE NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT fk_shipments_fulfillment FOREIGN KEY (fulfillment_id) REFERENCES fulfillments(id),
  CONSTRAINT uk_shipments_tracking_number UNIQUE (tracking_number),
  INDEX idx_shipments_order (order_id),
  INDEX idx_shipments_fulfillment (fulfillment_id),
  INDEX idx_shipments_status_created (status, created_at),
  INDEX idx_shipments_delivery_partner (delivery_partner_id, status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS tracking_events (
  id BINARY(16) NOT NULL PRIMARY KEY,
  shipment_id BINARY(16) NOT NULL,
  status VARCHAR(30) NOT NULL,
  location VARCHAR(160) NOT NULL,
  description VARCHAR(500) NOT NULL,
  event_time TIMESTAMP(6) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT fk_tracking_events_shipment FOREIGN KEY (shipment_id) REFERENCES shipments(id) ON DELETE CASCADE,
  INDEX idx_tracking_events_shipment_time (shipment_id, event_time),
  INDEX idx_tracking_events_status_time (status, event_time)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS carrier_retry_attempts (
  id BINARY(16) NOT NULL PRIMARY KEY,
  shipment_id BINARY(16) NOT NULL,
  idempotency_key VARCHAR(100) NOT NULL,
  attempt_number INT NOT NULL,
  outcome VARCHAR(30) NOT NULL,
  carrier_status INT,
  error_code VARCHAR(80),
  retryable BOOLEAN NOT NULL DEFAULT FALSE,
  started_at TIMESTAMP(6) NOT NULL,
  completed_at TIMESTAMP(6),
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT fk_carrier_retry_attempt_shipment FOREIGN KEY (shipment_id) REFERENCES shipments(id),
  CONSTRAINT uk_carrier_retry_shipment_attempt UNIQUE (shipment_id, attempt_number),
  CONSTRAINT uk_carrier_retry_request_attempt UNIQUE (shipment_id, idempotency_key, attempt_number),
  INDEX idx_carrier_retry_shipment (shipment_id, attempt_number)
) ENGINE=InnoDB;
