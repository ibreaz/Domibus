package eu.domibus.plugin.ws.backend.reliability;

import eu.domibus.common.MessageStatus;
import eu.domibus.ext.domain.AlertEventDTO;
import eu.domibus.ext.domain.AlertLevelDTO;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.ext.services.PluginEventExtService;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogDao;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageStatus;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.backend.reliability.strategy.WSPluginRetryStrategy;
import eu.domibus.plugin.ws.backend.reliability.strategy.WSPluginRetryStrategyProvider;
import eu.domibus.plugin.ws.backend.reliability.strategy.WSPluginRetryStrategyType;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRule;
import eu.domibus.plugin.ws.exception.WSPluginException;
import eu.domibus.plugin.ws.property.WSPluginPropertyManager;
import org.junit.jupiter.api.Disabled;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Date;

import static eu.domibus.plugin.ws.property.WSPluginPropertyManager.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
public class WSPluginBackendReliabilityServiceTest {

    public static final Date ONE_MINUTE_AGO = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusMinutes(1)
            .toInstant());

    public static final Date YESTERDAY = Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(1)
            .toInstant());

    public static final Date A_DATE = Date.from(LocalDateTime.of(2020, 12, 31, 23, 59)
            .toInstant(ZoneOffset.UTC));

    public static final Date NEW_DATE = Date.from(LocalDateTime.of(2030, 12, 31, 23, 59)
            .atZone(ZoneOffset.UTC).toInstant());

    public static final long ID = 12L;

    public static final int RETRY_COUNT = 5;

    private static final int RETRY_TIMOUT = 10;

    public static final int ATTEMPTS = 2;

    public static final boolean IS_ACTIVE = true;

    public static final String ALERT_LEVEL = "LOW";

    public static final String SUBJECT = "subject";

    public static final String BODY = "body";

    @InjectMocks
    private WSPluginBackendReliabilityService reliabilityService;

    @Mock
    private WSBackendMessageLogDao wsBackendMessageLogDao;

    @Mock
    protected DomibusPropertyExtService domibusPropertyProvider;

    @Mock
    protected WSPluginRetryStrategyProvider strategyProvider;

    @Mock
    protected PluginEventExtService pluginEventExtService;

    @Mock
    protected WSPluginPropertyManager wsPluginPropertyManager;

    @Mock WSBackendMessageLogEntity backendMessage;
    @Mock WSPluginDispatchRule rule;
    @Mock WSPluginRetryStrategy retryStrategy;

    @Test
    public void updateNextAttempt() {
        Mockito.when(backendMessage.getEntityId()).thenReturn(1L);
        Mockito.when(backendMessage.getMessageId()).thenReturn("messageId");
        Mockito.when(backendMessage.getNextAttempt()).thenReturn(A_DATE);
        Mockito.when(rule.getRetryStrategy()).thenReturn(WSPluginRetryStrategyType.CONSTANT);
        Mockito.when(strategyProvider.getStrategy(WSPluginRetryStrategyType.CONSTANT)).thenReturn(retryStrategy);
        Mockito.when(rule.getRetryCount()).thenReturn(RETRY_COUNT);
        Mockito.when(rule.getRetryTimeout()).thenReturn(RETRY_TIMOUT);
        Mockito.when(retryStrategy.calculateNextAttempt(A_DATE, RETRY_COUNT, RETRY_TIMOUT)).thenReturn(NEW_DATE);

        reliabilityService.setWaitingForRetry(backendMessage, rule);

        Mockito.verify(backendMessage).setNextAttempt(NEW_DATE);
        Mockito.verify(backendMessage).setBackendMessageStatus(WSBackendMessageStatus.WAITING_FOR_RETRY);
    }

    @Test
    void updateNextAttempt_noStrategy() {
        Mockito.when(backendMessage.getNextAttempt()).thenReturn(A_DATE);
        Mockito.when(rule.getRetryStrategy()).thenReturn(WSPluginRetryStrategyType.CONSTANT);
        Mockito.when(strategyProvider.getStrategy(WSPluginRetryStrategyType.CONSTANT)).thenReturn(null);

        Assertions.assertThrows(WSPluginException.class, () -> reliabilityService.setWaitingForRetry(backendMessage, rule));
    }

    @Test
    public void hasAttemptsLeft_true() {
        Mockito.when(backendMessage.getSendAttempts()).thenReturn(ATTEMPTS);
        Mockito.when(backendMessage.getSendAttemptsMax()).thenReturn(10);
        Mockito.when(backendMessage.getCreationTime()).thenReturn(ONE_MINUTE_AGO);
        Assertions.assertTrue(reliabilityService.hasAttemptsLeft(backendMessage, RETRY_TIMOUT));
    }

    @Test
    public void hasAttemptsLeft_false() {
        Mockito.when(backendMessage.getSendAttempts()).thenReturn(ATTEMPTS);
        Mockito.when(backendMessage.getSendAttemptsMax()).thenReturn(10);
        Mockito.when(backendMessage.getCreationTime()).thenReturn(YESTERDAY);
        Assertions.assertFalse(reliabilityService.hasAttemptsLeft(backendMessage, RETRY_TIMOUT));
    }

    @Test
    public void hasAttemptsLeft_outOfAttempt() {
        Mockito.when(backendMessage.getSendAttempts()).thenReturn(15);
        Mockito.when(backendMessage.getSendAttemptsMax()).thenReturn(10);
        Mockito.when(backendMessage.getCreationTime()).thenReturn(ONE_MINUTE_AGO);
        Assertions.assertFalse(reliabilityService.hasAttemptsLeft(backendMessage, RETRY_TIMOUT));
    }

    @Test
    public void setFailed() {
        WSBackendMessageLogEntity backendMessageLogEntity = new WSBackendMessageLogEntity();
        reliabilityService.setFailed(backendMessageLogEntity);
        Assertions.assertNotNull(backendMessageLogEntity.getFailed());
        Assertions.assertEquals(WSBackendMessageStatus.SEND_FAILURE, backendMessageLogEntity.getBackendMessageStatus());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleReliability_hasAttemptsLeft() {
        Mockito.when(backendMessage.getSendAttempts()).thenReturn(ATTEMPTS);
        Mockito.when(backendMessage.getCreationTime()).thenReturn(ONE_MINUTE_AGO);
        Mockito.when(rule.getRetry()).thenReturn("OK");
        Mockito.when(rule.getRetryTimeout()).thenReturn(RETRY_TIMOUT);
        Mockito.doReturn(true).when(reliabilityService).hasAttemptsLeft(backendMessage, RETRY_TIMOUT);
        Mockito.doNothing().when(reliabilityService).setWaitingForRetry(backendMessage, rule);

        reliabilityService.handleReliability(backendMessage, rule);

        Mockito.verify(backendMessage).setSendAttempts(ATTEMPTS + 1);
        Mockito.verify(backendMessage).setNextAttempt(ONE_MINUTE_AGO);
        Mockito.verify(backendMessage).setScheduled(false);
        Mockito.verify(wsBackendMessageLogDao).update(backendMessage);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void handleReliability_noAttemptsLeft() {
        Mockito.when(backendMessage.getSendAttempts()).thenReturn(ATTEMPTS);
        Mockito.when(backendMessage.getCreationTime()).thenReturn(ONE_MINUTE_AGO);
        Mockito.when(rule.getRetry()).thenReturn("OK");
        Mockito.when(rule.getRetryTimeout()).thenReturn(RETRY_TIMOUT);
        Mockito.doReturn(false).when(reliabilityService).hasAttemptsLeft(backendMessage, RETRY_TIMOUT);
        Mockito.doNothing().when(reliabilityService).setFailed(backendMessage);
        Mockito.doNothing().when(reliabilityService).createEventForAlert(backendMessage, rule);

        reliabilityService.handleReliability(backendMessage, rule);

        Mockito.verify(backendMessage).setSendAttempts(ATTEMPTS + 1);
        Mockito.verify(backendMessage).setNextAttempt(ONE_MINUTE_AGO);
        Mockito.verify(backendMessage).setScheduled(false);
        Mockito.verify(wsBackendMessageLogDao).update(backendMessage);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createEventForAlert() {
        Mockito.when(wsPluginPropertyManager.getKnownBooleanPropertyValue(PUSH_ALERT_ACTIVE)).thenReturn(IS_ACTIVE);
        Mockito.when(wsPluginPropertyManager.getKnownPropertyValue(PUSH_ALERT_LEVEL)).thenReturn(ALERT_LEVEL);
        Mockito.when(wsPluginPropertyManager.getKnownPropertyValue(PUSH_ALERT_EMAIL_SUBJECT)).thenReturn(SUBJECT);
        Mockito.when(wsPluginPropertyManager.getKnownPropertyValue(PUSH_ALERT_EMAIL_BODY)).thenReturn(BODY);
        Mockito.doReturn(BODY).when(reliabilityService).getEmailBody(backendMessage, rule, BODY);

        reliabilityService.createEventForAlert(backendMessage, rule);

        Mockito.verify(pluginEventExtService).enqueueMessageEvent(Mockito.argThat(alertEventDTO ->
                AlertLevelDTO.LOW.equals(alertEventDTO.getAlertLevelDTO()) &&
                        BODY.equals(alertEventDTO.getEmailBody()) &&
                        SUBJECT.equals(alertEventDTO.getEmailSubject())
        ));
    }

    @Test
    public void getEmailBody() {
        Mockito.when(rule.getRuleName()).thenReturn("ruleName");
        Mockito.when(rule.getRecipient()).thenReturn("finalRecipient");
        Mockito.when(rule.getEndpoint()).thenReturn("endpoint");
        Mockito.when(rule.getRetry()).thenReturn("retry");
        Mockito.when(rule.getTypes()).thenReturn(Arrays.asList(WSBackendMessageType.SEND_FAILURE, WSBackendMessageType.SUBMIT_MESSAGE));
        Mockito.when(backendMessage.getMessageId()).thenReturn("messageId");
        Mockito.when(backendMessage.getOriginalSender()).thenReturn("originalSender");
        Mockito.when(backendMessage.getMessageStatus()).thenReturn(MessageStatus.ACKNOWLEDGED);
        Mockito.when(backendMessage.getType()).thenReturn(WSBackendMessageType.DELETED);

        String unformattedBody = "{rule.name} - " +
                "{rule.recipient} - " +
                "{rule.endpoint} - " +
                "{rule.retry} - " +
                "{rule.types} - " +
                "{message.messageId} - " +
                "{message.originalSender} - " +
                "{message.messageStatus} - " +
                "{message.type}";

        String result = reliabilityService.getEmailBody(backendMessage, rule, unformattedBody);

        Assertions.assertEquals("ruleName - finalRecipient - endpoint - retry - [SEND_FAILURE, SUBMIT_MESSAGE] - messageId - originalSender - ACKNOWLEDGED - DELETED", result);
    }
}
