package com.metaarch.payment.payment;

import java.math.BigDecimal;
import java.util.UUID;

public record RazorpayCheckoutResponse(UUID paymentId, UUID orderId, String keyId,
    String razorpayOrderId, BigDecimal amount, String currency, String receipt) { }
