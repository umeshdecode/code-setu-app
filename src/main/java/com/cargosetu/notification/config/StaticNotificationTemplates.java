package com.cargosetu.notification.config;

import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Static, in-code templates for the non-EMAIL channels (SMS/PUSH/WHATSAPP), which are
 * all short, plain-text one-liners that don't warrant individual files the way EMAIL
 * bodies do (see {@code templates/email/events/}).
 */
public final class StaticNotificationTemplates {

    public record TemplateText(String subject, String body) {
    }

    private static final Map<String, TemplateText> TEMPLATES = new HashMap<>();
    /** Hindi texts, same keys. A missing entry falls back to English. */
    private static final Map<String, TemplateText> TEMPLATES_HI = new HashMap<>();

    static {
        put(NotificationEventType.CUSTOMER_CREATED, NotificationChannel.SMS,
                null,
                "Hello {{name}}, welcome to CargoSetu! Your account is active.");

        put(NotificationEventType.STAFF_CREATED, NotificationChannel.SMS,
                null,
                "Hello {{name}}, welcome to the team! Your username is {{username}}.");

        put(NotificationEventType.BOOKING_CREATED, NotificationChannel.SMS,
                null,
                "Booking confirmed: {{bookingNumber}}. Pickup: {{pickupLocation}}. Thanks for choosing CargoSetu!");

        put(NotificationEventType.OTP_SMS, NotificationChannel.SMS,
                null,
                "Your CargoSetu OTP is {{otpCode}}. Please do not share it with anyone.");

        put(NotificationEventType.TRIP_ASSIGNED_STAFF, NotificationChannel.PUSH,
                "Trip {{tripNumber}} assigned",
                "{{driverName}} is assigned to trip {{tripNumber}}: {{sourceCity}} -> {{destinationCity}}");

        put(NotificationEventType.CHAT_MESSAGE_RECEIVED, NotificationChannel.PUSH,
                "New message from {{senderName}}",
                "{{messagePreview}}");

        put(NotificationEventType.LOGIN, NotificationChannel.PUSH,
                "New login to your account",
                "Hello {{name}}, a new login to your CargoSetu account was detected on {{loginTime}} from {{device}}.");

        put(NotificationEventType.TRIP_START, NotificationChannel.PUSH,
                "Trip {{tripNumber}} started",
                "{{driverName}} has started trip {{tripNumber}}: {{sourceCity}} -> {{destinationCity}}");

        put(NotificationEventType.TRIP_END, NotificationChannel.PUSH,
                "Trip {{tripNumber}} completed",
                "Trip {{tripNumber}} ({{sourceCity}} -> {{destinationCity}}) has been completed.");

        put(NotificationEventType.DRIVER_AVAILABLE, NotificationChannel.PUSH,
                "Driver available near {{location}}",
                "A driver with vehicle {{vehicleNumber}} is now available near {{location}}.");

        put(NotificationEventType.LOAD_AVAILABLE, NotificationChannel.PUSH,
                "New load available: {{sourceCity}} -> {{destinationCity}}",
                "A new load is available from {{sourceCity}} to {{destinationCity}}. Tap to view details.");
    }

    static {
        hi(NotificationEventType.CUSTOMER_CREATED, NotificationChannel.SMS,
                null,
                "नमस्ते {{name}}, CargoSetu में आपका स्वागत है! आपका खाता चालू हो गया है।");

        hi(NotificationEventType.STAFF_CREATED, NotificationChannel.SMS,
                null,
                "नमस्ते {{name}}, टीम में आपका स्वागत है! आपका यूज़रनेम {{username}} है।");

        hi(NotificationEventType.BOOKING_CREATED, NotificationChannel.SMS,
                null,
                "बुकिंग पक्की: {{bookingNumber}}। पिकअप: {{pickupLocation}}। CargoSetu चुनने के लिए धन्यवाद!");

        hi(NotificationEventType.OTP_SMS, NotificationChannel.SMS,
                null,
                "आपका CargoSetu OTP {{otpCode}} है। इसे किसी के साथ साझा न करें।");

        hi(NotificationEventType.TRIP_ASSIGNED_STAFF, NotificationChannel.PUSH,
                "ट्रिप {{tripNumber}} सौंपी गई",
                "{{driverName}} को ट्रिप {{tripNumber}} सौंपी गई: {{sourceCity}} -> {{destinationCity}}");

        hi(NotificationEventType.CHAT_MESSAGE_RECEIVED, NotificationChannel.PUSH,
                "{{senderName}} का नया संदेश",
                "{{messagePreview}}");

        hi(NotificationEventType.LOGIN, NotificationChannel.PUSH,
                "आपके खाते में नया लॉगिन",
                "नमस्ते {{name}}, आपके CargoSetu खाते में {{loginTime}} पर {{device}} से नया लॉगिन हुआ है।");

        hi(NotificationEventType.TRIP_START, NotificationChannel.PUSH,
                "ट्रिप {{tripNumber}} शुरू हुई",
                "{{driverName}} ने ट्रिप {{tripNumber}} शुरू की: {{sourceCity}} -> {{destinationCity}}");

        hi(NotificationEventType.TRIP_END, NotificationChannel.PUSH,
                "ट्रिप {{tripNumber}} पूरी हुई",
                "ट्रिप {{tripNumber}} ({{sourceCity}} -> {{destinationCity}}) पूरी हो गई है।");

        hi(NotificationEventType.DRIVER_AVAILABLE, NotificationChannel.PUSH,
                "{{location}} के पास ड्राइवर उपलब्ध",
                "गाड़ी {{vehicleNumber}} वाला एक ड्राइवर अब {{location}} के पास उपलब्ध है।");

        hi(NotificationEventType.LOAD_AVAILABLE, NotificationChannel.PUSH,
                "नया माल उपलब्ध: {{sourceCity}} -> {{destinationCity}}",
                "{{sourceCity}} से {{destinationCity}} के लिए नया माल उपलब्ध है। देखने के लिए टैप करें।");
    }

    private StaticNotificationTemplates() {
    }

    public static Optional<TemplateText> find(NotificationEventType eventType, NotificationChannel channel) {
        return Optional.ofNullable(TEMPLATES.get(key(eventType, channel)));
    }

    /** The text in a language (EN / HI); Hindi falls back to English when it has no entry. */
    public static Optional<TemplateText> find(NotificationEventType eventType, NotificationChannel channel, String language) {
        if (com.cargosetu.i18n.Lang.HI.equals(com.cargosetu.i18n.Lang.normalize(language))) {
            TemplateText hindi = TEMPLATES_HI.get(key(eventType, channel));
            if (hindi != null) return Optional.of(hindi);
        }
        return find(eventType, channel);
    }

    /** Every English entry with a Hindi entry missing, for the guard test. */
    public static java.util.Set<String> missingHindi() {
        java.util.Set<String> missing = new java.util.TreeSet<>(TEMPLATES.keySet());
        missing.removeAll(TEMPLATES_HI.keySet());
        return missing;
    }

    /** Exposes all entries for the admin read-only template listing. */
    public static Map<String, TemplateText> all() {
        return TEMPLATES;
    }

    private static void put(NotificationEventType eventType, NotificationChannel channel, String subject, String body) {
        TEMPLATES.put(key(eventType, channel), new TemplateText(subject, body));
    }

    private static void hi(NotificationEventType eventType, NotificationChannel channel, String subject, String body) {
        TEMPLATES_HI.put(key(eventType, channel), new TemplateText(subject, body));
    }

    private static String key(NotificationEventType eventType, NotificationChannel channel) {
        return eventType.name() + "|" + channel.name();
    }
}
