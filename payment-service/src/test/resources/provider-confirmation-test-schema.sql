CREATE TABLE provider_payment_bindings (provider_payment_id VARCHAR(128) PRIMARY KEY, payment_id VARCHAR(36) NOT NULL UNIQUE);
CREATE TABLE provider_payment_receipts (event_id VARCHAR(128) PRIMARY KEY, provider_payment_id VARCHAR(128) NOT NULL, evidence_id VARCHAR(128) NOT NULL, body_hash VARCHAR(64) NOT NULL);
CREATE TABLE payment_refunds (id VARCHAR(36) PRIMARY KEY, payment_id VARCHAR(36) NOT NULL, provider_refund_id VARCHAR(128) NOT NULL UNIQUE, amount DECIMAL(19,2) NOT NULL, reason VARCHAR(255), status VARCHAR(30) NOT NULL, created_at TIMESTAMP(6) NOT NULL);
