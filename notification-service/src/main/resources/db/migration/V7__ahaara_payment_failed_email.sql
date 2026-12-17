UPDATE notification_templates
SET subject_template = 'Payment not completed | Ahaara',
    message_template = 'Hi there,\n\nRazorpay reported that the payment for order {{orderNumber}} was not completed. You have not been charged for this failed attempt.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nAmount: INR {{amount}}\nPayment reference: {{paymentReference}}\n\nYou can return to Ahaara and try payment again. If your bank shows a debit, please contact support with the payment reference.\n\nThank you,\nAhaara'
WHERE notification_type = 'PAYMENT_FAILED'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';

INSERT INTO notification_templates(id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-payment-failed-email', 'PAYMENT_FAILED', 'EMAIL',
       'Payment not completed | Ahaara',
       'Hi there,\n\nRazorpay reported that the payment for order {{orderNumber}} was not completed. You have not been charged for this failed attempt.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nAmount: INR {{amount}}\nPayment reference: {{paymentReference}}\n\nYou can return to Ahaara and try payment again. If your bank shows a debit, please contact support with the payment reference.\n\nThank you,\nAhaara',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'PAYMENT_FAILED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
