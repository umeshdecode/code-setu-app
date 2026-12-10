package com.cargosetu.sms;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SmsServiceTest {

    static class FakeGateway implements SmsProvider {
        final List<String> sent = new ArrayList<>();
        boolean fail;
        public String name() { return "android_gateway"; }
        public void send(String phone, String text) throws SmsSendException {
            if (fail) throw new SmsSendException("down");
            sent.add(phone);
        }
    }

    private final SmsLogRepository repo = mock(SmsLogRepository.class);
    private final FakeGateway gateway = new FakeGateway();

    private SmsService service(String provider, int cap) {
        return new SmsService(List.of(new LogSmsProvider(), gateway), repo, provider, cap,
                ZoneId.of("Asia/Kolkata"), Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneId.of("UTC")));
    }

    @Test
    void sendsAndLogsUnderCap() throws Exception {
        when(repo.countByProviderAndStatusAndCreatedAtGreaterThanEqual(any(), any(), any())).thenReturn(89L);
        service("android_gateway", 90).send("+919876543210", "hi", "OTP_LOGIN");
        assertEquals(List.of("+919876543210"), gateway.sent);
        verify(repo).save(argThat(l -> l.getStatus() == SmsLog.Status.SENT));
    }

    @Test
    void stopsAtCap() {
        when(repo.countByProviderAndStatusAndCreatedAtGreaterThanEqual(any(), any(), any())).thenReturn(90L);
        assertThrows(SmsCapReachedException.class,
                () -> service("android_gateway", 90).send("+919876543210", "hi", "OTP_LOGIN"));
        assertTrue(gateway.sent.isEmpty());
        verify(repo).save(argThat(l -> l.getStatus() == SmsLog.Status.CAP_REACHED));
    }

    @Test
    void failureIsLoggedAndRethrown() {
        gateway.fail = true;
        assertThrows(SmsSendException.class, () -> service("android_gateway", 0).send("+91", "hi", "X"));
        verify(repo).save(argThat(l -> l.getStatus() == SmsLog.Status.FAILED));
    }

    @Test
    void logProviderHasNoCap() throws Exception {
        service("log", 1).send("+919876543210", "hi", "OTP_LOGIN");
        verify(repo, never()).countByProviderAndStatusAndCreatedAtGreaterThanEqual(any(), any(), any());
    }

    @Test
    void unknownProviderFailsAtStartup() {
        assertThrows(IllegalStateException.class, () -> service("msg91", 90));
    }
}
