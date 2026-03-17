package eu.domibus.core.ebms3.sender;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.logging.DomibusLogger;
import mockit.Expectations;
import mockit.FullVerifications;
import mockit.Injectable;
import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Date;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.1.4
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(JMockitExtension.class)
public class AbstractMessageSenderListenerTest {

    @Tested(availableDuringSetup = true)
    private AbstractMessageSenderListener abstractMessageSenderListener;

    @Injectable
    private DomainContextProvider domainContextProvider;

    @Injectable
    private MessageSenderService messageSenderService;

    @Injectable
    private UserMessageDefaultService userMessageService;

    @Injectable
    private DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    private DateUtilImpl dateUtil;

    @Injectable
    private DomibusLogger domibusLogger;

    @BeforeEach
    public void setup() {
        new Expectations() {{
            abstractMessageSenderListener.getLogger();
            result = domibusLogger;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_debugLogDisabled() {
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = false;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(100L, "");

        new FullVerifications() {{
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            times = 0;
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_zeroMinutesDuration() {
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 0;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(100L, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.debug("Maximum allowed time in minutes is currently ignored [{}]", 0);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_negativeDuration() {
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = -100;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(100L, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.debug("Maximum allowed time in minutes is currently ignored [{}]", -100);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_zeroTimestamp() {
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 1;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(0L, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_negativeTimestamp() {
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 1;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(-100L, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForLessThanConfiguredDuration() {
        final Date now = new Date();
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 7;
            dateUtil.getDateMinutesAgo(7);
            result = now;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(now.getTime() + 1000, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForExactlySameConfiguredDuration() {
        final Date now = new Date();
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 7;
            dateUtil.getDateMinutesAgo(7);
            result = now;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(now.getTime(), "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
            times = 0;
        }};
    }

    @Test
    public void validateEnqueuedMessageDuration_messageEnqueuedForMoreThanConfiguredDuration() {
        final Date now = new Date();
        new Expectations() {{
            domibusLogger.isDebugEnabled();
            result = true;
            domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            result = 7;
            dateUtil.getDateMinutesAgo(7);
            result = now;
        }};

        abstractMessageSenderListener.validateEnqueuedMessageDuration(now.getTime() - 1000, "");

        new FullVerifications() {{
            domibusLogger.debug("Validating the enqueued duration for [{}]", anyString);
            domibusLogger.warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", anyString, anyInt);
        }};
    }
}
