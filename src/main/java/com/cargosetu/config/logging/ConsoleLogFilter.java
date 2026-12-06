package com.cargosetu.config.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the console quiet: lets through ERROR (and above) from every logger,
 * plus INFO/WARN only from an allow-list of logger names (startup and
 * Liquibase changeset logs). Configured from logback.xml, e.g.
 * <pre>
 * &lt;filter class="com.cargosetu.config.logging.ConsoleLogFilter"&gt;
 *     &lt;allowedLogger&gt;liquibase.changelog&lt;/allowedLogger&gt;
 * &lt;/filter&gt;
 * </pre>
 * An allowed entry matches the logger with that exact name and its children
 * ("liquibase" matches "liquibase.changelog" but not "liquibasex").
 */
public class ConsoleLogFilter extends Filter<ILoggingEvent> {

    private final List<String> allowedLoggers = new ArrayList<>();
    private Level alwaysLevel = Level.ERROR;
    private Level allowedLevel = Level.INFO;

    @Override
    public FilterReply decide(ILoggingEvent event) {
        Level level = event.getLevel();
        if (level.isGreaterOrEqual(alwaysLevel)) {
            return FilterReply.NEUTRAL;
        }
        if (level.isGreaterOrEqual(allowedLevel) && isAllowed(event.getLoggerName())) {
            return FilterReply.NEUTRAL;
        }
        return FilterReply.DENY;
    }

    private boolean isAllowed(String loggerName) {
        if (loggerName == null) {
            return false;
        }
        for (String prefix : allowedLoggers) {
            if (loggerName.equals(prefix) || loggerName.startsWith(prefix + ".")) {
                return true;
            }
        }
        return false;
    }

    /** Called by logback once per &lt;allowedLogger&gt; element. */
    public void addAllowedLogger(String loggerName) {
        if (loggerName != null && !loggerName.isBlank()) {
            allowedLoggers.add(loggerName.trim());
        }
    }

    /** Level that always reaches the console, from any logger. Default ERROR. */
    public void setAlwaysLevel(String level) {
        this.alwaysLevel = Level.toLevel(level, Level.ERROR);
    }

    /** Lowest level shown for allow-listed loggers. Default INFO. */
    public void setAllowedLevel(String level) {
        this.allowedLevel = Level.toLevel(level, Level.INFO);
    }
}
