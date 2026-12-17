package com.metaarch.payment.payment;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;

public record InitiatePaymentRequest(@NotNull UUID orderId) { }
