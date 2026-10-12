package eu.domibus;

import eu.domibus.backendConnector.TestFSPluginMock;
import eu.domibus.backendConnector.TestFSPluginPropertyManager;
import eu.domibus.backendConnector.TestWSPluginMock;
import eu.domibus.backendConnector.TestWSPluginPropertyManager;
import eu.domibus.common.MessageSendFailedEvent;
import eu.domibus.core.error.ErrorLogEntry;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.test.AbstractIT;
import eu.domibus.test.common.BackendConnectorMock;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Assertions;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class AbstractTomcatTestIT extends AbstractIT {
    protected static final String CSRF_COOKIE_NAME = "XSRF-TOKEN";
    protected static final String CSRF_HEADER_NAME = "X-XSRF-TOKEN";

    @Autowired
    protected BackendConnectorMock backendConnectorMock;

    @Autowired
    protected ErrorLogService errorLogService;

    @Override
    protected List<BackendConnector<?, ?>> getBackendConnectors() {
        return Arrays.asList(backendConnectorMock);
    }

    /**
     * Not a JUnit @TempDir: EhCache keeps the .lock file of its disk store open while the (cached) Spring context is alive,
     * so JUnit cannot delete the directory after the test class on Windows. The directory is removed by mvn clean instead.
     */
    private static final Path CACHE_DIR = Path.of("target", "ehcache-" + UUID.randomUUID());

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("domibus.cache.location",
                () -> CACHE_DIR.toAbsolutePath().toString());
    }

    /**
     * the @Configuration is enabled for ALL tests. Even it's defined in one subclass.
     */
    @Configuration
    static class ContextConfiguration {
        @Bean
        public TestWSPluginMock testWSPluginMock(TestWSPluginPropertyManager testWSPluginPropertyManager) {
            return new TestWSPluginMock(testWSPluginPropertyManager);
        }

        @Bean
        public TestFSPluginMock testWSFsPluginMockPluginMock(TestFSPluginPropertyManager testPluginPropertyManager) {
            return new TestFSPluginMock(testPluginPropertyManager);
        }

        @Bean
        public DomibusQuartzStarter domibusQuartzStarter() {
            return Mockito.mock(DomibusQuartzStarter.class);
        }
    }

    public static RequestPostProcessor csrfCookie() {
        String csrfToken = "csrf-token-" + System.currentTimeMillis();
        return csrfCookie(csrfToken);
    }

    public static RequestPostProcessor csrfCookie(String csrfToken) {
        return request -> {
            request.setCookies(new Cookie(CSRF_COOKIE_NAME, csrfToken));
            request.addHeader(CSRF_HEADER_NAME, csrfToken);
            return request;
        };
    }

    public void checkSendFailureNotificationProducer(String expected) {
        MessageSendFailedEvent messageSendFailedEvent = backendConnectorMock.getMessageSendFailedEvent();
        Assertions.assertNotNull(messageSendFailedEvent);
        List<ErrorLogEntry> errorsForMessage = errorLogService.getErrorsForMessage(messageSendFailedEvent.getMessageId());
        assertEquals(1, errorsForMessage.size());
        assertThat(errorsForMessage.get(0).getErrorDetail(), containsString(expected));
    }
}
