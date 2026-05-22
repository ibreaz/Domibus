package eu.domibus.core.ebms3.sender;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.logging.DomibusLogger;
import org.apache.cxf.common.i18n.Exception;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.jms.JMSException;
import jakarta.jms.Message;

import java.util.Date;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES;
import static org.mockito.Mockito.*;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.1.4
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class AbstractMessageSenderListenerTest {

    @InjectMocks
    private AbstractMessageSenderListener abstractMessageSenderListener;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private MessageSenderService messageSenderService;

    @Mock
    private UserMessageDefaultService userMessageService;

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private DateUtilImpl dateUtil;

    @Mock
    private JmsUtil jmsUtil;

    @Mock
    private DomibusLogger domibusLogger;

    @Mock
    private Message message;

    @BeforeEach
    public void setup() {
        when(abstractMessageSenderListener.getLogger()).thenReturn(domibusLogger);
    }

    @Test
    public void validateEnqueuedMessageDuration_debugLogDisabled() throws JMSException {

        when(domibusLogger.isDebugEnabled()).thenReturn(false);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusPropertyProvider, never()).getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
        verify(message, never()).getJMSTimestamp();
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_zeroMinutesDuration() throws JMSException {

        when(domibusLogger.isDebugEnabled()).thenReturn(true);

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(0);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger).debug("Maximum allowed time in minutes is currently ignored [{}]", 0);
        verify(message, never()).getJMSTimestamp();
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_negativeDuration() throws JMSException {

        when(domibusLogger.isDebugEnabled()).thenReturn(true);

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(-100);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger).debug("Maximum allowed time in minutes is currently ignored [{}]", -100);
        verify(message, never()).getJMSTimestamp();
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_JMSException() throws JMSException {
        final JMSException jmsException = new JMSException("");
        when(domibusLogger.isDebugEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(1);
        when(message.getJMSTimestamp()).thenThrow(jmsException);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger).debug(eq("Error getting the message JMS timestamp for [{}]"), anyString(), eq(jmsException));
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_zeroJMSTimestamp() throws JMSException {

        when(domibusLogger.isDebugEnabled()).thenReturn(true);

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(1);

        when(message.getJMSTimestamp()).thenReturn(0L);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_negativeJMSTimestamp() throws JMSException {

        when(domibusLogger.isDebugEnabled()).thenReturn(true);

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(1);

        when(message.getJMSTimestamp()).thenReturn(-100L);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }


    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForLessThanConfiguredDuration() throws JMSException {
        final Date now = new Date();
        when(domibusLogger.isDebugEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(7);
        when(message.getJMSTimestamp()).thenReturn(now.getTime() + 1000);
        when(dateUtil.getDateMinutesAgo(7)).thenReturn(now);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForExactlySameConfiguredDuration() throws JMSException {
        final Date now = new Date();
        when(domibusLogger.isDebugEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(7);
        when(message.getJMSTimestamp()).thenReturn(now.getTime());
        when(dateUtil.getDateMinutesAgo(7)).thenReturn(now);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger, never()).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }

    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForMoreThanConfiguredDuration() throws JMSException {
        final Date now = new Date();
        when(domibusLogger.isDebugEnabled()).thenReturn(true);
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES)).thenReturn(7);
        when(message.getJMSTimestamp()).thenReturn(now.getTime() - 1000);
        when(dateUtil.getDateMinutesAgo(7)).thenReturn(now);

        abstractMessageSenderListener.validateEnqueuedMessageDuration(message, "");
        verify(domibusLogger).debug(eq("Validating the enqueued duration for [{}]"), anyString());
        verify(domibusLogger).warn(eq("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes"), anyString(), anyInt());
    }
}