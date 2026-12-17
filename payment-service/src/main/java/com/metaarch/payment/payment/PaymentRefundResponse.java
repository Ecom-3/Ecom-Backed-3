package com.metaarch.payment.payment;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentRefundResponse(String refundId, BigDecimal amount, String reason, String status, Instant createdAt) { }
