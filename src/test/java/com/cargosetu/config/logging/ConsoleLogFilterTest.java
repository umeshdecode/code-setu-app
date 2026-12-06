package com.cargosetu.config.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.spi.FilterReply;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConsoleLogFilterTest {

    private ConsoleLogFilter filter;

    @BeforeEach
    void setUp() {
        filter = new ConsoleLogFilter();
        filter.addAllowedLogger("liquibase.changelog");
        filter.addAllowedLogger("com.cargosetu.CargoSetuAppApplication");
        filter.start();
    }

    private FilterReply decide(String logger, Level level) {
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName(logger);
        event.setLevel(level);
        event.setMessage("m");
        return filter.decide(event);
    }

    @Test
    void errorsFromAnyLoggerPass() {
        assertEquals(FilterReply.NEUTRAL, decide("org.apache.kafka.clients.NetworkClient", Level.ERROR));
        assertEquals(FilterReply.NEUTRAL, decide("com.cargosetu.service.Foo", Level.ERROR));
    }

    @Test
    void infoAndWarnFromOtherLoggersAreDropped() {
        assertEquals(FilterReply.DENY, decide("org.apache.kafka.clients.NetworkClient", Level.WARN));
        assertEquals(FilterReply.DENY, decide("org.apache.kafka.clients.consumer.ConsumerConfig", Level.INFO));
        assertEquals(FilterReply.DENY, decide("com.cargosetu.service.Foo", Level.INFO));
    }

    @Test
    void allowListedLoggersShowInfoButNotDebug() {
        assertEquals(FilterReply.NEUTRAL, decide("liquibase.changelog", Level.INFO));
        assertEquals(FilterReply.NEUTRAL, decide("com.cargosetu.CargoSetuAppApplication", Level.INFO));
        assertEquals(FilterReply.DENY, decide("liquibase.changelog", Level.DEBUG));
        assertEquals(FilterReply.DENY, decide("liquibase.changelogx", Level.INFO));
    }
}
