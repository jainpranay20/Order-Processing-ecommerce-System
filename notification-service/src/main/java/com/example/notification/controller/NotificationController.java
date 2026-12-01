package com.example.notification.controller;

import com.example.notification.dto.NotificationResponse;
import com.example.notification.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * GET /api/notifications?orderId={orderId} — all notifications for an order.
     */
    @GetMapping
    public ResponseEntity<List<NotificationResponse>> getNotifications(@RequestParam String orderId) {
        return ResponseEntity.ok(notificationService.getNotifications(orderId));
    }
}
