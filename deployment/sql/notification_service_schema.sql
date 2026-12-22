-- Additive, idempotent notification-service schema bootstrap.
-- Contains no sample notifications. The three active templates are the
-- production email defaults from V6-V8, used by the Ahaara payment/order flows.

USE `notification-service`;

CREATE TABLE IF NOT EXISTS notifications (
  id BINARY(16) NOT NULL PRIMARY KEY,
  customer_id BINARY(16) NOT NULL,
  order_id BINARY(16),
  notification_type VARCHAR(40) NOT NULL,
  channel VARCHAR(20) NOT NULL,
  recipient VARCHAR(255),
  subject VARCHAR(255) NOT NULL,
  message TEXT NOT NULL,
  status VARCHAR(20) NOT NULL,
  source_event_id BINARY(16),
  failure_reason VARCHAR(500),
  sent_at TIMESTAMP(6),
  scheduled_at DATETIME(6),
  read_at TIMESTAMP(6),
  cleared_at TIMESTAMP(6),
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_notifications_source_event UNIQUE (source_event_id),
  INDEX idx_notifications_customer_created (customer_id, created_at),
  INDEX idx_notifications_order_created (order_id, created_at),
  INDEX idx_notifications_type (notification_type),
  INDEX idx_notifications_channel (channel),
  INDEX idx_notifications_status_created (status, created_at),
  INDEX idx_notifications_customer_cleared (customer_id, cleared_at, created_at),
  INDEX idx_notifications_status_scheduled_at (status, scheduled_at)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS notification_templates (
  id BINARY(16) NOT NULL PRIMARY KEY,
  name VARCHAR(120) NOT NULL,
  notification_type VARCHAR(40) NOT NULL,
  channel VARCHAR(20) NOT NULL,
  subject_template VARCHAR(255) NOT NULL,
  message_template TEXT NOT NULL,
  status VARCHAR(20) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  CONSTRAINT uk_notification_templates_name UNIQUE (name),
  INDEX idx_notification_templates_type_channel_status (notification_type, channel, status)
) ENGINE=InnoDB;

-- Bring older notification tables forward without replacing their rows.
SET @notification_schema = DATABASE();
SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@notification_schema AND table_name='notifications' AND column_name='read_at') = 0,
  'ALTER TABLE notifications ADD COLUMN read_at TIMESTAMP(6) NULL', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;

SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@notification_schema AND table_name='notifications' AND column_name='cleared_at') = 0,
  'ALTER TABLE notifications ADD COLUMN cleared_at TIMESTAMP(6) NULL', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;

SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=@notification_schema AND table_name='notifications' AND column_name='scheduled_at') = 0,
  'ALTER TABLE notifications ADD COLUMN scheduled_at DATETIME(6) NULL AFTER sent_at', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;

-- Replace the historic enum checks with the complete current NotificationType list.
SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=@notification_schema AND table_name='notifications' AND constraint_name='notifications_chk_2' AND constraint_type='CHECK') > 0,
  'ALTER TABLE notifications DROP CHECK notifications_chk_2', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;
SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=@notification_schema AND table_name='notifications' AND constraint_name='notifications_chk_2' AND constraint_type='CHECK') = 0,
  'ALTER TABLE notifications ADD CONSTRAINT notifications_chk_2 CHECK (notification_type IN (''ORDER_CREATED'',''ORDER_CONFIRMED'',''ORDER_STATUS_UPDATED'',''ORDER_CANCELLED'',''PAYMENT_SUCCESS'',''PAYMENT_FAILED'',''PAYMENT_REFUNDED'',''PAYMENT_REFUND_INITIATED'',''PAYMENT_REFUND_COMPLETED'',''FULFILLMENT_CREATED'',''SHIPMENT_CREATED'',''SHIPMENT_DELIVERED'',''DELIVERY_OTP'',''PROMOTION''))', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;

SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=@notification_schema AND table_name='notification_templates' AND constraint_name='notification_templates_chk_2' AND constraint_type='CHECK') > 0,
  'ALTER TABLE notification_templates DROP CHECK notification_templates_chk_2', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;
SET @notification_sql = IF(
  (SELECT COUNT(*) FROM information_schema.table_constraints WHERE constraint_schema=@notification_schema AND table_name='notification_templates' AND constraint_name='notification_templates_chk_2' AND constraint_type='CHECK') = 0,
  'ALTER TABLE notification_templates ADD CONSTRAINT notification_templates_chk_2 CHECK (notification_type IN (''ORDER_CREATED'',''ORDER_CONFIRMED'',''ORDER_STATUS_UPDATED'',''ORDER_CANCELLED'',''PAYMENT_SUCCESS'',''PAYMENT_FAILED'',''PAYMENT_REFUNDED'',''PAYMENT_REFUND_INITIATED'',''PAYMENT_REFUND_COMPLETED'',''FULFILLMENT_CREATED'',''SHIPMENT_CREATED'',''SHIPMENT_DELIVERED'',''PROMOTION''))', 'SELECT 1'
);
PREPARE notification_stmt FROM @notification_sql;
EXECUTE notification_stmt;
DEALLOCATE PREPARE notification_stmt;

INSERT INTO notification_templates
  (id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-success-email', 'PAYMENT_SUCCESS', 'EMAIL',
       'Order {{orderNumber}} confirmed | Ahaara',
       'Your payment was received for order {{orderNumber}}. This email contains your order details and payment confirmation.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_SUCCESS' AND channel = 'EMAIL' AND status = 'ACTIVE'
);

INSERT INTO notification_templates
  (id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-failed-email', 'PAYMENT_FAILED', 'EMAIL',
       'Payment not completed | Ahaara',
       'Hi there,\n\nRazorpay reported that the payment for order {{orderNumber}} was not completed. You have not been charged for this failed attempt.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nAmount: INR {{amount}}\nPayment reference: {{paymentReference}}\n\nYou can return to Ahaara and try payment again. If your bank shows a debit, please contact support with the payment reference.\n\nThank you,\nAhaara',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_FAILED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);

INSERT INTO notification_templates
  (id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-refund-completed-email', 'PAYMENT_REFUND_COMPLETED', 'EMAIL',
       'Your refund is complete | Ahaara',
       'Hi there,\n\nYour refund for order {{orderNumber}} has been completed.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nRefunded amount: {{currency}} {{refundAmount}}\nPayment reference: {{paymentReference}}\n\nAfter the refund is completed, banks usually take 5–6 working days to credit the amount.\n\nThank you,\nAhaara',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_REFUND_COMPLETED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);

INSERT INTO notification_templates
  (id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-order-confirmed-email', 'ORDER_CONFIRMED', 'EMAIL',
       'Order {{orderNumber}} confirmed | Ahaara',
       'Your order {{orderNumber}} at {{storeId}} has been confirmed. The order summary is included in this email.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'ORDER_CONFIRMED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);

INSERT INTO notification_templates
  (id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-order-cancelled-email', 'ORDER_CANCELLED', 'EMAIL',
       'Your order was cancelled | Ahaara',
       'Your order {{orderNumber}} was cancelled. Order total: INR {{totalAmount}}. Payment status: {{paymentStatus}}.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'ORDER_CANCELLED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
