-- Allow the delivery verification notifications already represented by
-- NotificationType.DELIVERY_OTP in the application.
ALTER TABLE notifications DROP CHECK notifications_chk_2;

ALTER TABLE notifications
  ADD CONSTRAINT notifications_chk_2 CHECK (notification_type IN (
    'ORDER_CREATED', 'ORDER_CONFIRMED', 'ORDER_STATUS_UPDATED', 'ORDER_CANCELLED',
    'PAYMENT_SUCCESS', 'PAYMENT_FAILED', 'PAYMENT_REFUNDED', 'PAYMENT_REFUND_INITIATED',
    'PAYMENT_REFUND_COMPLETED', 'FULFILLMENT_CREATED', 'SHIPMENT_CREATED',
    'SHIPMENT_DELIVERED', 'DELIVERY_OTP', 'PROMOTION'
  ));
