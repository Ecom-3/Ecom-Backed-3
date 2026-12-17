ALTER TABLE notification_templates DROP CHECK notification_templates_chk_2;
ALTER TABLE notification_templates
  ADD CONSTRAINT notification_templates_chk_2 CHECK (notification_type IN (
    'ORDER_CREATED', 'ORDER_CONFIRMED', 'ORDER_STATUS_UPDATED', 'ORDER_CANCELLED',
    'PAYMENT_SUCCESS', 'PAYMENT_FAILED', 'PAYMENT_REFUNDED', 'PAYMENT_REFUND_INITIATED',
    'PAYMENT_REFUND_COMPLETED', 'FULFILLMENT_CREATED', 'SHIPMENT_CREATED',
    'SHIPMENT_DELIVERED', 'PROMOTION'
  ));

UPDATE notification_templates
SET subject_template = 'Order {{orderNumber}} confirmed | Ahaara',
    message_template = 'Your order {{orderNumber}} at {{storeId}} has been confirmed. The order summary is included in this email.'
WHERE notification_type = 'ORDER_CONFIRMED'
  AND channel = 'EMAIL'
  AND status = 'ACTIVE';

INSERT INTO notification_templates(id, name, notification_type, channel, subject_template, message_template, status, created_at, updated_at)
SELECT UUID_TO_BIN(UUID()), 'ahaara-order-confirmed-email', 'ORDER_CONFIRMED', 'EMAIL',
       'Order {{orderNumber}} confirmed | Ahaara',
       'Your order {{orderNumber}} at {{storeId}} has been confirmed. The order summary is included in this email.',
       'ACTIVE', NOW(6), NOW(6)
WHERE NOT EXISTS (
  SELECT 1 FROM notification_templates
  WHERE notification_type = 'ORDER_CONFIRMED' AND channel = 'EMAIL' AND status = 'ACTIVE'
);
