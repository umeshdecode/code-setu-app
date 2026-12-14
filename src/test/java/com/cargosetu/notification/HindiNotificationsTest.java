package com.cargosetu.notification;

import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.Staff;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.infrastructure.channel.NotificationChannelSender;
import com.cargosetu.notification.model.NotificationAudit;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import com.cargosetu.notification.repository.NotificationAuditRepository;
import com.cargosetu.notification.service.NotificationProcessingServiceImpl;
import com.cargosetu.notification.service.RecipientLanguageResolver;
import com.cargosetu.notification.service.TemplateRenderingService.RenderedNotification;
import com.cargosetu.notification.service.TemplateRenderingServiceImpl;
import com.cargosetu.repo.StaffRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Phase G5: notifications go out in the reader's language. */
class HindiNotificationsTest {

    private final TemplateRenderingServiceImpl rendering = new TemplateRenderingServiceImpl();

    @Test
    void customerEmailInHindiWithHindiFooter() {
        Map<String, Object> vars = Map.of("name", "Asha", "tripNumber", "T-1", "sourceCity", "Pune",
                "destinationCity", "Delhi", "driverName", "Ravi", "driverPhone", "98");
        RenderedNotification hi = rendering.renderEmailForEvent(NotificationEventType.TRIP_START, vars, "HI");
        assertEquals("ट्रिप T-1 शुरू हुई", hi.subject());
        assertTrue(hi.body().contains("आपकी ट्रिप"), hi.body());
        assertTrue(hi.body().contains("सर्वाधिकार सुरक्षित"));
        assertTrue(hi.body().contains("lang=\"hi\""));

        RenderedNotification en = rendering.renderEmailForEvent(NotificationEventType.TRIP_START, vars, null);
        assertEquals("Trip T-1 has started", en.subject());
        assertTrue(en.body().contains("All rights reserved."));
    }

    @Test
    void supportAlertStaysEnglish() {
        RenderedNotification r = rendering.renderEmailForEvent(NotificationEventType.INQUIRY_CREATED_SUPPORT,
                Map.of("inquiryNumber", "Q1"), "HI");
        assertTrue(r.subject().startsWith("New Customer Inquiry"));
        assertTrue(r.body().contains("All rights reserved."));
    }

    @Test
    void pushUsesEachStaffMembersLanguage() throws Exception {
        StaffRepository staff = mock(StaffRepository.class);
        Staff hindi = new Staff();
        hindi.setPreferredLanguage("HI");
        Staff english = new Staff();
        when(staff.findById(1L)).thenReturn(Optional.of(hindi));
        when(staff.findById(2L)).thenReturn(Optional.of(english));
        NotificationAuditRepository audits = mock(NotificationAuditRepository.class);
        when(audits.save(any())).thenAnswer(i -> i.getArgument(0));
        List<NotificationAudit> sent = new ArrayList<>();
        NotificationChannelSender push = mock(NotificationChannelSender.class);
        when(push.supports(NotificationChannel.PUSH)).thenReturn(true);
        doAnswer(i -> sent.add(i.getArgument(0))).when(push).send(any());

        var service = new NotificationProcessingServiceImpl(audits, rendering, List.of(push),
                new RecipientLanguageResolver(staff, mock(CustomerRepository.class)));
        service.processEvent(new GenericNotificationEvent(NotificationEventType.TRIP_END,
                List.of("STAFF:1", "STAFF:2"), NotificationChannel.PUSH,
                Map.of("tripNumber", "T-9", "sourceCity", "Pune", "destinationCity", "Delhi")));

        assertEquals(2, sent.size());
        NotificationAudit toHindi = sent.stream().filter(a -> a.getRecipient().equals("STAFF:1")).findFirst().orElseThrow();
        NotificationAudit toEnglish = sent.stream().filter(a -> a.getRecipient().equals("STAFF:2")).findFirst().orElseThrow();
        assertEquals("ट्रिप T-9 पूरी हुई", toHindi.getSubject());
        assertEquals("Trip T-9 completed", toEnglish.getSubject());
    }

    @Test
    void smsUsesTheEventLanguage() throws Exception {
        NotificationAuditRepository audits = mock(NotificationAuditRepository.class);
        when(audits.save(any())).thenAnswer(i -> i.getArgument(0));
        List<NotificationAudit> sent = new ArrayList<>();
        NotificationChannelSender sms = mock(NotificationChannelSender.class);
        when(sms.supports(NotificationChannel.SMS)).thenReturn(true);
        doAnswer(i -> sent.add(i.getArgument(0))).when(sms).send(any());
        var service = new NotificationProcessingServiceImpl(audits, rendering, List.of(sms),
                new RecipientLanguageResolver(mock(StaffRepository.class), mock(CustomerRepository.class)));
        service.processEvent(new GenericNotificationEvent(NotificationEventType.CUSTOMER_CREATED,
                List.of("+919800000000"), NotificationChannel.SMS, Map.of("name", "Asha"), "HI"));
        assertEquals("नमस्ते Asha, CargoSetu में आपका स्वागत है! आपका खाता चालू हो गया है।", sent.get(0).getMessageBody());
    }
}
