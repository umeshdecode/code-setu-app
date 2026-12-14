package com.cargosetu.notification.event;

import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A notification to send. {@code language} (EN / HI, null = English) is the reader's language
 * for email and SMS recipients; PUSH recipients ("STAFF:12", "CUSTOMER:7") use their own saved
 * language instead.
 */
public record GenericNotificationEvent(
    UUID eventId,
    NotificationEventType templateCode,
    List<String> recipients,
    NotificationChannel channel,
    Map<String, Object> variables,
    Instant timestamp,
    String language
) implements NotificationEvent {

    public GenericNotificationEvent(UUID eventId, NotificationEventType templateCode, List<String> recipients,
                                    NotificationChannel channel, Map<String, Object> variables, Instant timestamp) {
        this(eventId, templateCode, recipients, channel, variables, timestamp, null);
    }

    public GenericNotificationEvent(NotificationEventType templateCode, List<String> recipients, NotificationChannel channel, Map<String, Object> variables) {
        this(templateCode, recipients, channel, variables, null);
    }

    public GenericNotificationEvent(NotificationEventType templateCode, List<String> recipients, NotificationChannel channel,
                                    Map<String, Object> variables, String language) {
        this(UUID.randomUUID(), templateCode, recipients, channel, variables, Instant.now(), language);
    }

    @Override
    public UUID getEventId() {
        return eventId;
    }

    @Override
    public Instant getTimestamp() {
        return timestamp;
    }

    @Override
    public String getEventName() {
        return templateCode.name();
    }
}
