package com.example.payment.dto;

import com.example.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
    UUID          id,
    String        orderId,
    PaymentStatus status,
    BigDecimal    amount,
    String        rejectionReason,
    Instant       createdAt
) {}
