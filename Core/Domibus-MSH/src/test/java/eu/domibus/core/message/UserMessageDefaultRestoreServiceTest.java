package eu.domibus.core.message;

import eu.domibus.api.message.UserMessageException;
import eu.domibus.api.messaging.MessageNotFoundException;
import eu.domibus.api.model.*;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.pmode.PModeServiceHelper;
import eu.domibus.api.pmode.domain.LegConfiguration;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.core.audit.AuditService;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.pull.PullMessageService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.scheduler.DomibusQuartzStarter;
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Date;
import java.util.UUID;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MESSAGE_RESEND_MAX_MESSAGE_COUNT;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Soumya
 * @since 4.2.2
 */ // TODO IB if you have some time it would be good to delete this class and create an it test
@ExtendWith(JMockitExtension.class)
public class UserMessageDefaultRestoreServiceTest {

    @Tested
    UserMessageDefaultRestoreService restoreService;

    @Injectable
    PModeService pModeService;

    @Injectable
    PModeServiceHelper pModeServiceHelper;

    @Injectable
    MessageExchangeService messageExchangeService;

    @Injectable
    private UserMessageLogDefaultService userMessageLogDefaultService;

    @Injectable
    private UserMessageDao userMessageDao;

    @Injectable
    private PModeProvider pModeProvider;

    @Injectable
    private PullMessageService pullMessageService;

    @Injectable
    protected UserMessageDefaultService userMessageDefaultService;

    @Injectable
    private AuditService auditService;

    @Injectable
    private DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    private UserMessageRestoreDao userMessageRestoreDao;

    @Injectable
    private DomibusQuartzStarter domibusQuartzStarter;

    @Injectable
    private PlatformTransactionManager transactionManager;

    @Injectable
    private MessagesLogService messagesLogService;

    @Injectable
    private UserMessageLogDao userMessageLogDao;

    @Injectable
    private DateUtil dateUtil;


    @Test
    public void testMaxAttemptsConfigurationWhenNoLegIsFound() {
        final String legName = "leg1";

        new Expectations(restoreService) {{
            pModeService.getLegConfiguration(legName);
            result = null;

        }};

        final Integer maxAttemptsConfiguration = restoreService.getMaxAttemptsConfiguration(legName);
        assertEquals(1, (int) maxAttemptsConfiguration);
    }

    @Test
    public void testMaxAttemptsConfiguration(@Injectable final LegConfiguration legConfiguration) {
        final String legName = "leg1";
        final Integer pModeMaxAttempts = 5;

        new Expectations(restoreService) {{
            pModeService.getLegConfiguration(legName);
            result = legConfiguration;

            pModeServiceHelper.getMaxAttempts(legConfiguration);
            result = pModeMaxAttempts;

        }};

        final Integer maxAttemptsConfiguration = restoreService.getMaxAttemptsConfiguration(legName);
        assertEquals(pModeMaxAttempts, maxAttemptsConfiguration);
    }

    @Test
    public void testComputeMaxAttempts(@Injectable final UserMessageLog userMessageLog) {
        final String legName = "leg1";
        final Integer pModeMaxAttempts = 5;

        new Expectations(restoreService) {{
            restoreService.getMaxAttemptsConfiguration(legName);
            result = pModeMaxAttempts;

            userMessageLog.getSendAttemptsMax();
            result = pModeMaxAttempts;

        }};

        final Integer maxAttemptsConfiguration = restoreService.computeNewMaxAttempts(userMessageLog, legName);
        assertEquals(11, (int) maxAttemptsConfiguration);
    }

    @Test
    public void test_ResendFailedOrSendEnqueuedMessage_MessageNotFound() {
        final String messageId = UUID.randomUUID().toString();

        new Expectations() {{
            userMessageLogDefaultService.findByMessageId(messageId, MSHRole.SENDING);
            result = null;
        }};

        try {
            //tested method
            restoreService.resendEnqueuedFailedOrWaitingMessage(messageId);
            Assertions.fail("Exception expected");
        } catch (Exception e) {
            Assertions.assertEquals(MessageNotFoundException.class, e.getClass());
        }

        new FullVerifications() {
        };
    }

    @Test
    public void test_ResendFailedOrSendEnqueuedMessage_SendEnqueuedAndAudit(final @Injectable UserMessageLog userMessageLog) {
        final String messageId = UUID.randomUUID().toString();

        new Expectations(userMessageDefaultService) {{
            userMessageLogDefaultService.findByMessageId(messageId, MSHRole.SENDING);
            result = userMessageLog;

            userMessageLog.getMessageStatus();
            result = MessageStatus.SEND_ENQUEUED;
        }};

        //tested method
        restoreService.resendEnqueuedFailedOrWaitingMessage(messageId);

        new FullVerifications(userMessageDefaultService) {{
            UserMessageLog actualMessageLog;
            userMessageDefaultService.sendEnqueuedMessage(actualMessageLog = withCapture()); //method tested in UserMessageDefaultServiceTest.test_sendEnqueued
            Assertions.assertSame(userMessageLog, actualMessageLog);

            String actualMessageId;
            auditService.addMessageResentAudit(actualMessageId = withCapture());
            Assertions.assertEquals(messageId, actualMessageId);
        }};
    }
}
