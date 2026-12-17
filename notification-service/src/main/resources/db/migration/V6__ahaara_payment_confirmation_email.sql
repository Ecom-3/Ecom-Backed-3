UPDATE notification_templates
SET subject_template = 'Order {{orderNumber}} confirmed | Ahaara',
    message_template = 'Your payment was received for order {{orderNumber}}. This email contains your order details and payment confirmation.'
WHERE notification_type = 'PAYMENT_SUCCESS'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';

INSERT INTO notification_templates(id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-success-email', 'PAYMENT_SUCCESS', 'EMAIL',
       'Order {{orderNumber}} confirmed | Ahaara',
       'Your payment was received for order {{orderNumber}}. This email contains your order details and payment confirmation.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_SUCCESS' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
