package com.metaarch.payment.payment;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record RazorpayRefundRequest(@DecimalMin("0.01") BigDecimal amount,
    @Size(max=255) String reason) { }
