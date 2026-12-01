package com.garagepro.service;

import com.garagepro.entity.AppNotification;
import com.garagepro.entity.AppUser;
import com.garagepro.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Persists a notification and pushes it to the recipient's private STOMP queue (/user/queue/notifications). */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final SimpMessagingTemplate messagingTemplate;

    public NotificationService(NotificationRepository notifications, SimpMessagingTemplate messagingTemplate) {
        this.notifications = notifications;
        this.messagingTemplate = messagingTemplate;
    }

    public AppNotification send(AppUser recipient, String title, String message) {
        AppNotification saved = notifications.save(new AppNotification(recipient, title, message));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", saved.getId());
        payload.put("title", saved.getTitle());
        payload.put("message", saved.getMessage());
        payload.put("readFlag", saved.isReadFlag());
        payload.put("createdAt", saved.getCreatedAt().toString());
        push(recipient, "/queue/notifications", payload);
        return saved;
    }

    /** Sends a transient (non-persisted) event, e.g. a live mechanic location. */
    public void push(AppUser recipient, String destination, Object payload) {
        try {
            messagingTemplate.convertAndSendToUser(recipient.getEmail(), destination, payload);
        } catch (Exception ex) {
            // The notification is already stored in MySQL; the user will see it on next refresh.
            log.debug("WebSocket push skipped for user {}: {}", recipient.getId(), ex.getMessage());
        }
    }
}
