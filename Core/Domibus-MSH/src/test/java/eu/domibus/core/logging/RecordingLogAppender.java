package eu.domibus.core.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Captures lifecycle diagnostics while shutdown runs on another thread.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public class RecordingLogAppender extends AppenderBase<ILoggingEvent> {

    private final List<ILoggingEvent> events = new CopyOnWriteArrayList<>();

    public List<ILoggingEvent> getEvents() {
        return List.copyOf(events);
    }

    @Override
    protected void append(ILoggingEvent event) {
        events.add(event);
    }
}
