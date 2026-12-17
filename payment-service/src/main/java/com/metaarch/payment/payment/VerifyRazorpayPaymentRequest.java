package com.metaarch.payment.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VerifyRazorpayPaymentRequest(@NotBlank @Size(max=128) String razorpayOrderId,
    @NotBlank @Size(max=128) String razorpayPaymentId,
    @NotBlank @Size(max=128) String razorpaySignature) { }
