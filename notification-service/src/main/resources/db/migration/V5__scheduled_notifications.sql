ALTER TABLE notifications
  ADD COLUMN scheduled_at DATETIME(6) NULL AFTER sent_at;

CREATE INDEX idx_notifications_status_scheduled_at
  ON notifications(status, scheduled_at);
