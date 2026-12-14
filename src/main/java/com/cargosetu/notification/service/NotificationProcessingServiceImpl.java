package com.cargosetu.notification.service;

import com.cargosetu.notification.config.StaticNotificationTemplates;
import com.cargosetu.notification.config.StaticNotificationTemplates.TemplateText;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.infrastructure.channel.NotificationChannelSender;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationStatus;
import com.cargosetu.notification.model.NotificationAudit;
import com.cargosetu.notification.repository.NotificationAuditRepository;
import com.cargosetu.i18n.Lang;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationProcessingServiceImpl implements NotificationProcessingService {

    private final NotificationAuditRepository auditRepository;
    private final TemplateRenderingService renderingService;
    private final List<NotificationChannelSender> channelSenders;
    private final RecipientLanguageResolver languageResolver;

    @Override
    public void processEvent(GenericNotificationEvent event) {
        log.info("Processing generic notification event: {} (ID: {})", event.templateCode(), event.eventId());

        // Each reader gets the text in their own language (Hindi or English).
        Map<String, List<String>> byLanguage = new LinkedHashMap<>();
        for (String recipient : event.recipients()) {
            if (recipient == null || recipient.isBlank()) {
                continue;
            }
            String lang = languageResolver.languageOf(recipient.trim(), event.language());
            byLanguage.computeIfAbsent(lang, k -> new ArrayList<>()).add(recipient);
        }
        for (Map.Entry<String, List<String>> group : byLanguage.entrySet()) {
            String[] rendered = render(event, group.getKey());
            send(event, group.getValue(), rendered[0], rendered[1]);
        }
    }

    /** Subject and body of the event in a language. */
    private String[] render(GenericNotificationEvent event, String language) {
        boolean hindi = Lang.HI.equals(language);
        String renderedSubject;
        String renderedBody;

        if (event.channel() == NotificationChannel.EMAIL) {
            // EMAIL templates live on disk under templates/email/events/ (falls back to
            // fallback.html internally if the event has no file of its own).
            try {
                TemplateRenderingService.RenderedNotification rendered =
                        renderingService.renderEmailForEvent(event.templateCode(), event.variables(), language);
                renderedSubject = rendered.subject();
                renderedBody = rendered.body();
            } catch (Exception e) {
                log.warn("Failed to render EMAIL template for {}: {} — using a generic fallback message",
                        event.templateCode(), e.getMessage());
                renderedSubject = (hindi ? "सूचना: " : "Notification: ") + event.templateCode().humanize();
                renderedBody = genericBody(event, hindi);
            }
        } else {
            // SMS/PUSH/WHATSAPP templates are short, static plain-text entries.
            TemplateText template = StaticNotificationTemplates.find(event.templateCode(), event.channel(), language).orElse(null);
            if (template != null) {
                try {
                    renderedSubject = renderingService.renderSubject(template.subject(), event.variables(), event.channel());
                    renderedBody = renderingService.render(template.body(), event.variables(), event.channel());
                } catch (Exception e) {
                    log.warn("Failed to render template for {} ({}): {} — falling back to plain placeholder substitution",
                            event.templateCode(), event.channel(), e.getMessage());
                    renderedSubject = renderingService.render(template.subject(), event.variables());
                    renderedBody = renderingService.render(template.body(), event.variables());
                }
            } else {
                log.warn("No static template found for {} ({}) — using a generic fallback message",
                        event.templateCode(), event.channel());
                renderedSubject = null;
                renderedBody = genericBody(event, hindi);
            }
        }

        log.info("Final rendered template for {} ({}, {}) before send:\nSubject: {}\nBody:\n{}",
                event.templateCode(), event.channel(), language, renderedSubject, renderedBody);
        return new String[]{renderedSubject, renderedBody};
    }

    private static String genericBody(GenericNotificationEvent event, boolean hindi) {
        return hindi
                ? event.templateCode().humanize() + " के बारे में आपके लिए एक नई सूचना है।"
                : "You have a new notification regarding " + event.templateCode().humanize() + ".";
    }

    private void send(GenericNotificationEvent event, List<String> recipients, String renderedSubject, String renderedBody) {
        // For each recipient, create a PENDING audit record and send
        for (String recipient : recipients) {
            if (recipient == null || recipient.isBlank()) {
                continue;
            }

            // Sanitize recipient: trim whitespaces
            String cleanRecipient = recipient.trim();

            // Ensure SMS recipient is in international E.164 format (starts with '+')
            if (event.channel() == NotificationChannel.SMS && !cleanRecipient.startsWith("+")) {
                cleanRecipient = "+" + cleanRecipient;
            }

            NotificationAudit audit = new NotificationAudit();
            audit.setEventId(event.eventId());
            audit.setRecipient(cleanRecipient);
            audit.setChannel(event.channel());
            audit.setTemplateCode(event.templateCode().name());
            audit.setSubject(renderedSubject);
            audit.setMessageBody(renderedBody);
            audit.setStatus(NotificationStatus.PENDING);
            audit.setRetryCount(0);

            audit = auditRepository.save(audit);

            // Find the strategy sender
            NotificationChannelSender sender = channelSenders.stream()
                    .filter(s -> s.supports(event.channel()))
                    .findFirst()
                    .orElse(null);

            if (sender == null) {
                String errorMsg = "No sender found supporting channel: " + event.channel();
                log.error(errorMsg);
                audit.setStatus(NotificationStatus.FAILED);
                audit.setFailureReason(errorMsg);
                auditRepository.save(audit);
                continue;
            }

            // Send with retry delegate
            try {
                sender.send(audit);

                if (audit.getStatus() == NotificationStatus.SENT) {
                    log.info("Successfully sent {} ({}) to {}. Final template sent:\nSubject: {}\nBody:\n{}",
                            event.templateCode(), event.channel(), cleanRecipient,
                            audit.getSubject(), audit.getMessageBody());
                }
            } catch (Exception e) {
                log.error("Failed to send notification to {} after retries: {}", cleanRecipient, e.getMessage());
            }
        }
    }
}
