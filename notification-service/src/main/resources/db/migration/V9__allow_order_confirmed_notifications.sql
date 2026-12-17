-- Keep the persisted notification types in sync with NotificationType.
-- Earlier local databases had an automatically named check constraint that
-- did not include ORDER_CONFIRMED, so paid order confirmations could not save.
ALTER TABLE notifications DROP CHECK notifications_chk_2;

ALTER TABLE notifications
  ADD CONSTRAINT notifications_chk_2 CHECK (notification_type IN (
    'ORDER_CREATED', 'ORDER_CONFIRMED', 'ORDER_STATUS_UPDATED', 'ORDER_CANCELLED',
    'PAYMENT_SUCCESS', 'PAYMENT_FAILED', 'PAYMENT_REFUNDED', 'PAYMENT_REFUND_INITIATED',
    'PAYMENT_REFUND_COMPLETED', 'FULFILLMENT_CREATED', 'SHIPMENT_CREATED',
    'SHIPMENT_DELIVERED', 'PROMOTION'
  ));
