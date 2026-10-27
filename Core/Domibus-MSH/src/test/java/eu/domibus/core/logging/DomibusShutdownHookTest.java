package eu.domibus.core.logging;

import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownHookTest {

    @Test
    void hookKeepsExistingShutdownBehaviour() {
        LoggerContext context = new LoggerContext();
        context.start();
        DomibusShutdownHook domibusShutdownHook = new DomibusShutdownHook();
        domibusShutdownHook.setContext(context);

        domibusShutdownHook.run();

        assertFalse(context.isStarted());
    }
}
