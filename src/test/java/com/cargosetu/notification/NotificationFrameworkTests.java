package com.cargosetu.notification;

import com.cargosetu.notification.config.StaticNotificationTemplates;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationAudit;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.notification.model.NotificationStatus;
import com.cargosetu.notification.repository.NotificationAuditRepository;
import com.cargosetu.notification.service.TemplateRenderingService;
import com.cargosetu.notification.service.NotificationProcessingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class NotificationFrameworkTests {

    @Autowired
    private TemplateRenderingService renderingService;

    @Autowired
    private NotificationAuditRepository auditRepository;

    @Autowired
    private NotificationProcessingService processingService;

    @Test
    void testTemplateRendering_Success() {
        String template = "Hello {{name}}, welcome to {{company}}!";
        Map<String, Object> variables = Map.of(
                "name", "John Doe",
                "company", "CargoSetu"
        );

        String result = renderingService.render(template, variables);
        assertThat(result).isEqualTo("Hello John Doe, welcome to CargoSetu!");
    }

    @Test
    void testTemplateRendering_MissingVariable() {
        String template = "Hello {{name}}, your code is {{code}}.";
        Map<String, Object> variables = Map.of(
                "name", "Alice"
        );

        String result = renderingService.render(template, variables);
        // Missing key should be replaced by empty string
        assertThat(result).isEqualTo("Hello Alice, your code is .");
    }

    @Test
    void testStaticTemplates_StaffCreatedSms() {
        // SMS/PUSH templates are static entries in code (the old DB template table is gone).
        Optional<StaticNotificationTemplates.TemplateText> staffTemplate =
                StaticNotificationTemplates.find(NotificationEventType.STAFF_CREATED, NotificationChannel.SMS);

        assertThat(staffTemplate).isPresent();
        assertThat(staffTemplate.get().body()).contains("welcome").contains("{{username}}");
    }

    @Test
    void testNotificationProcessingPipeline() {
        UUID eventId = UUID.randomUUID();
        Map<String, Object> variables = Map.of(
                "name", "Asha",
                "username", "asha01"
        );
        GenericNotificationEvent event = new GenericNotificationEvent(
                eventId,
                NotificationEventType.STAFF_CREATED,
                List.of("+911234567890"),
                NotificationChannel.SMS,
                variables,
                java.time.Instant.now()
        );

        processingService.processEvent(event);

        List<NotificationAudit> audits = auditRepository.findByEventId(eventId);
        assertThat(audits).hasSize(1);

        NotificationAudit audit = audits.get(0);
        assertThat(audit.getRecipient()).isEqualTo("+911234567890");
        assertThat(audit.getMessageBody()).isEqualTo("Hello Asha, welcome to the team! Your username is asha01.");

        // SMS sending is mocked (app.notification.twilio.mock=true), so the send succeeds.
        assertThat(audit.getStatus()).isEqualTo(NotificationStatus.SENT);
    }
}
