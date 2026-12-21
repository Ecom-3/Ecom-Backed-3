UPDATE notification_templates
SET message_template = 'Hi there,\n\nYour refund for order {{orderNumber}} has been completed.\n\nOrder ID: {{orderId}}\nStore: {{storeId}}\nRefunded amount: {{currency}} {{refundAmount}}\nPayment reference: {{paymentReference}}\n\nAfter the refund is completed, banks usually take 5–6 working days to credit the amount.\n\nThank you,\nAhaara'
WHERE notification_type = 'PAYMENT_REFUND_COMPLETED'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';
