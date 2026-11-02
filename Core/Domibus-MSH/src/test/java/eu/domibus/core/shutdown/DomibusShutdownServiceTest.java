package eu.domibus.core.shutdown;

import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.messaging.DomibusStoppingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies submission admission and the shared shutdown/grace budgets.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class DomibusShutdownServiceTest {

    @Test
    void acceptsSubmissionsUntilShutdownStartsAndRejectsThemAfterwards() {
        MockEnvironment mockEnvironment = tomcatEnvironment();
        DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);
        assertDoesNotThrow(domibusShutdownService::checkSubmissionAllowed);
        assertFalse(domibusShutdownService.isStopping());

        boolean shutdownStarted = domibusShutdownService.beginShutdown();

        assertTrue(shutdownStarted);
        assertTrue(domibusShutdownService.isStopping());
        assertThrows(DomibusStoppingException.class, domibusShutdownService::checkSubmissionAllowed);
    }

    @Test
    void usesConfiguredTotalAndGracePeriods() {
        MockEnvironment mockEnvironment = tomcatEnvironment();
        DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);

        assertEquals(120_000, domibusShutdownService.remainingMillis());
        assertEquals(110_000, domibusShutdownService.gracePeriodRemainingMillis());
    }

    @Test
    void repeatedShutdownCannotRenewEitherDeadline() {
        MockEnvironment mockEnvironment = tomcatEnvironment();
        DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);
        boolean shutdownStarted = domibusShutdownService.beginShutdown();
        assertTrue(shutdownStarted);
        long remainingMillis = domibusShutdownService.remainingMillis();
        long gracePeriodRemainingMillis = domibusShutdownService.gracePeriodRemainingMillis();

        boolean shutdownRestarted = domibusShutdownService.beginShutdown();

        assertFalse(shutdownRestarted);
        assertTrue(domibusShutdownService.remainingMillis() <= remainingMillis);
        assertTrue(domibusShutdownService.gracePeriodRemainingMillis() <= gracePeriodRemainingMillis);
    }

    @Test
    void zeroGracePeriodRequiresNoWait() {
        MockEnvironment mockEnvironment = tomcatEnvironment();
        mockEnvironment.setProperty("domibus.shutdown.grace.period", "0");
        DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);

        domibusShutdownService.beginShutdown();

        assertEquals(0, domibusShutdownService.gracePeriodRemainingMillis());
    }

    @ParameterizedTest
    @ValueSource(strings = {"weblogic", "wildfly"})
    void otherApplicationServersRetainTheirExistingLifecycle(String server) {
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", server);
        DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);

        boolean shutdownStarted = domibusShutdownService.beginShutdown();

        assertFalse(domibusShutdownService.isEnabled());
        assertFalse(shutdownStarted);
        assertFalse(domibusShutdownService.isStopping());
        assertDoesNotThrow(domibusShutdownService::checkSubmissionAllowed);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "86401"})
    void rejectsMissingOrInvalidShutdownBudget(String seconds) {
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.grace.period", "0");
        if (seconds != null) {
            mockEnvironment.setProperty("domibus.shutdown.timeout", seconds);
        }

        assertThrows(DomibusPropertyException.class, () -> new DomibusShutdownService(mockEnvironment));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-1", "120", "121"})
    void rejectsMissingGracePeriodOrOneOutsideTheTotalBudget(String seconds) {
        MockEnvironment mockEnvironment = new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", "120");
        if (seconds != null) {
            mockEnvironment.setProperty("domibus.shutdown.grace.period", seconds);
        }

        assertThrows(DomibusPropertyException.class, () -> new DomibusShutdownService(mockEnvironment));
    }

    private MockEnvironment tomcatEnvironment() {
        return new MockEnvironment()
                .withProperty("domibus.environment.server.name", "tomcat")
                .withProperty("domibus.shutdown.timeout", "120")
                .withProperty("domibus.shutdown.grace.period", "110");
    }
}
