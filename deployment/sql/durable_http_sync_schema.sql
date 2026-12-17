-- Additive, idempotent durable HTTP-sync schema for existing service databases.
-- Mirrors the service V3/V11 migrations. Contains no business/demo rows.

CREATE TABLE IF NOT EXISTS sync_receiver_lock (
  id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT IGNORE INTO sync_receiver_lock (id) VALUES (1);

CREATE TABLE IF NOT EXISTS sync_inbox (
  source VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  event_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  body_hash VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  received_at BIGINT NOT NULL,
  PRIMARY KEY (source, event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS sync_outbox (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  event_id VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  target VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  aggregate_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  body LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  state VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  attempts INT NOT NULL,
  next_attempt BIGINT NOT NULL,
  lease_token VARCHAR(36) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  lease_until BIGINT,
  last_error VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  UNIQUE KEY event_id_target (event_id, target),
  KEY sync_outbox_due (state, next_attempt),
  KEY sync_outbox_ordering (target, aggregate_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
