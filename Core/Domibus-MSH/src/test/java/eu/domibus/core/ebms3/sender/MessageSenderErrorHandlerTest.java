package eu.domibus.core.ebms3.sender;

import eu.domibus.api.message.attempt.MessageAttempt;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.2.2
 */
@SuppressWarnings("ResultOfMethodCallIgnored")

@ExtendWith(MockitoExtension.class)
public class MessageSenderErrorHandlerTest {


    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MessageSenderErrorHandlerTest.class);

    public static final String MESSAGE_ID = "MESSAGE_ID";

    @InjectMocks
    private MessageSenderErrorHandler messageSenderErrorHandler;

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private UpdateRetryLoggingService updateRetryLoggingService;

    @Mock
    LegConfiguration legConfiguration;

    @Mock
    MessageExchangeConfiguration messageExchangeConfiguration;


    @Test
    @Disabled("EDELIVERY-16641")
    public void verifyHandler() throws EbMS3Exception {
        UserMessage userMessage = new UserMessage();
        when(userMessageDao.findByMessageId(anyString(), eq(MSHRole.SENDING))).thenReturn(userMessage);
        when(pModeProvider.getLegConfiguration(any(UserMessage.class), eq(MSHRole.SENDING), eq(ProcessingType.PUSH))).thenReturn(legConfiguration);

        messageSenderErrorHandler.handleError(new RuntimeException("Unexpected exception occured"));

        verify(userMessageDao).findByMessageId(anyString(), eq(MSHRole.SENDING));
        verify(pModeProvider).getLegConfiguration(any(UserMessage.class), eq(MSHRole.SENDING), eq(ProcessingType.PUSH));
        verify(updateRetryLoggingService).updatePushedMessageRetryLogging(eq(userMessage), eq(legConfiguration), any(MessageAttempt.class), isNull());
    }
}
