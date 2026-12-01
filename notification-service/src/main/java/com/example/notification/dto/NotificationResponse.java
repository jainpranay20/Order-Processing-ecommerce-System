package com.example.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
    UUID    id,
    String  orderId,
    String  eventType,
    String  message,
    Instant createdAt
) {}
