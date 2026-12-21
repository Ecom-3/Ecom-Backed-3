UPDATE notification_templates
SET subject_template = 'Your order was cancelled | Ahaara',
    message_template = 'Your order {{orderNumber}} was cancelled. Order total: INR {{totalAmount}}. Payment status: {{paymentStatus}}.'
WHERE notification_type = 'ORDER_CANCELLED'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';

INSERT INTO notification_templates(id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-order-cancelled-email', 'ORDER_CANCELLED', 'EMAIL',
       'Your order was cancelled | Ahaara',
       'Your order {{orderNumber}} was cancelled. Order total: INR {{totalAmount}}. Payment status: {{paymentStatus}}.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'ORDER_CANCELLED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
