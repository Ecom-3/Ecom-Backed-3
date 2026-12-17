-- Additive, idempotent payment-service schema bootstrap.
-- Mirrors V1/V4/V5 structures; contains no demo payments or transactions.

USE payment_service;

CREATE TABLE IF NOT EXISTS payments (
  id BINARY(16) NOT NULL PRIMARY KEY,
  order_id BINARY(16) NOT NULL,
  customer_id BINARY(16) NOT NULL,
  payment_reference VARCHAR(50) NOT NULL,
  amount DECIMAL(19,2) NOT NULL,
  currency VARCHAR(3) NOT NULL,
  payment_method VARCHAR(30) NOT NULL,
  status VARCHAR(30) NOT NULL,
  razorpay_order_id VARCHAR(128),
  razorpay_payment_id VARCHAR(128),
  signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
  refunded_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_payments_payment_reference UNIQUE (payment_reference),
  CONSTRAINT uk_payments_order UNIQUE (order_id),
  CONSTRAINT uk_payments_razorpay_order UNIQUE (razorpay_order_id),
  CONSTRAINT uk_payments_razorpay_payment UNIQUE (razorpay_payment_id),
  INDEX idx_payments_order (order_id),
  INDEX idx_payments_customer_created (customer_id, created_at),
  INDEX idx_payments_status_created (status, created_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payment_transactions (
  id BINARY(16) NOT NULL PRIMARY KEY,
  payment_id BINARY(16) NOT NULL,
  transaction_reference VARCHAR(60) NOT NULL,
  transaction_type VARCHAR(30) NOT NULL,
  amount DECIMAL(19,2) NOT NULL,
  status VARCHAR(30) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT fk_payment_transactions_payment FOREIGN KEY (payment_id) REFERENCES payments(id) ON DELETE CASCADE,
  CONSTRAINT uk_payment_transactions_reference UNIQUE (transaction_reference),
  INDEX idx_payment_transactions_payment (payment_id),
  INDEX idx_payment_transactions_type_status (transaction_type, status)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS payment_refunds (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  payment_id VARCHAR(36) NOT NULL,
  provider_refund_id VARCHAR(128) NOT NULL,
  amount DECIMAL(19,2) NOT NULL,
  reason VARCHAR(255),
  status VARCHAR(30) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_payment_refunds_provider UNIQUE (provider_refund_id),
  INDEX idx_payment_refunds_payment (payment_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS provider_payment_bindings (
  provider_payment_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL PRIMARY KEY,
  payment_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS provider_payment_receipts (
  event_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL PRIMARY KEY,
  provider_payment_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  evidence_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  body_hash VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- Upgrade an existing V1 payments table in place without touching payment rows.
SET @payment_schema = DATABASE();
SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@payment_schema AND table_name='payments' AND column_name='razorpay_order_id') = 0,
  'ALTER TABLE payments ADD COLUMN razorpay_order_id VARCHAR(128) NULL', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;

SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@payment_schema AND table_name='payments' AND column_name='razorpay_payment_id') = 0,
  'ALTER TABLE payments ADD COLUMN razorpay_payment_id VARCHAR(128) NULL', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;

SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@payment_schema AND table_name='payments' AND column_name='signature_verified') = 0,
  'ALTER TABLE payments ADD COLUMN signature_verified BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;

SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@payment_schema AND table_name='payments' AND column_name='refunded_amount') = 0,
  'ALTER TABLE payments ADD COLUMN refunded_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;

SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=@payment_schema AND table_name='payments' AND index_name='uk_payments_razorpay_order') = 0,
  'ALTER TABLE payments ADD CONSTRAINT uk_payments_razorpay_order UNIQUE (razorpay_order_id)', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;

SET @payment_sql = IF(
  (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=@payment_schema AND table_name='payments' AND index_name='uk_payments_razorpay_payment') = 0,
  'ALTER TABLE payments ADD CONSTRAINT uk_payments_razorpay_payment UNIQUE (razorpay_payment_id)', 'SELECT 1'
);
PREPARE payment_stmt FROM @payment_sql; EXECUTE payment_stmt; DEALLOCATE PREPARE payment_stmt;
