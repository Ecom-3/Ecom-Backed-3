UPDATE notification_templates
SET subject_template = 'Your refund is complete | Ahaara',
    message_template = 'Hi there,\n\nYour refund for order {{orderNumber}} has been completed.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nRefunded amount: {{currency}} {{refundAmount}}\nPayment reference: {{paymentReference}}\n\nThe time it takes for the funds to appear depends on your bank or payment provider.\n\nThank you,\nAhaara'
WHERE notification_type = 'PAYMENT_REFUND_COMPLETED'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';

INSERT INTO notification_templates(id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-refund-completed-email', 'PAYMENT_REFUND_COMPLETED', 'EMAIL',
       'Your refund is complete | Ahaara',
       'Hi there,\n\nYour refund for order {{orderNumber}} has been completed.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nRefunded amount: {{currency}} {{refundAmount}}\nPayment reference: {{paymentReference}}\n\nThe time it takes for the funds to appear depends on your bank or payment provider.\n\nThank you,\nAhaara',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_REFUND_COMPLETED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
