package eu.domibus.core.plugin.handler;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.plugin.Submission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 5.2.2
 */
class MessageSubmitterShutdownTest {

    private final MockEnvironment mockEnvironment = new MockEnvironment()
            .withProperty("domibus.environment.server.name", "tomcat")
            .withProperty("domibus.shutdown.timeout", "120")
            .withProperty("domibus.shutdown.grace.period", "0");

    private final DomibusShutdownService domibusShutdownService = new DomibusShutdownService(mockEnvironment);

    private final MessageSubmitterImpl messageSubmitterImpl = new MessageSubmitterImpl();

    private final BackendConnectorService backendConnectorService = mock(BackendConnectorService.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(messageSubmitterImpl, "domibusShutdownService", domibusShutdownService);
        ReflectionTestUtils.setField(messageSubmitterImpl, "backendConnectorService", backendConnectorService);
    }

    @Test
    void submissionPastTheAdmissionCheckKeepsItsBusinessValidationAfterShutdownStarts() {
        when(backendConnectorService.isBackendConnectorEnabled("thirdPartyPlugin")).thenAnswer(invocation -> {
            domibusShutdownService.beginShutdown();
            return false;
        });

        Submission submission = new Submission();
        assertThrows(DomibusCoreException.class, () -> messageSubmitterImpl.submitMessage(submission, "thirdPartyPlugin"));

        assertTrue(domibusShutdownService.isStopping());
    }
}
