ALTER TABLE payments
  ADD COLUMN razorpay_order_id VARCHAR(128) NULL,
  ADD COLUMN razorpay_payment_id VARCHAR(128) NULL,
  ADD COLUMN signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN refunded_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
  ADD CONSTRAINT uk_payments_razorpay_order UNIQUE (razorpay_order_id),
  ADD CONSTRAINT uk_payments_razorpay_payment UNIQUE (razorpay_payment_id);

CREATE TABLE payment_refunds (
  id VARCHAR(36) NOT NULL PRIMARY KEY,
  payment_id VARCHAR(36) NOT NULL,
  provider_refund_id VARCHAR(128) NOT NULL,
  amount DECIMAL(19,2) NOT NULL,
  reason VARCHAR(255),
  status VARCHAR(30) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_payment_refunds_provider UNIQUE (provider_refund_id),
  INDEX idx_payment_refunds_payment (payment_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
