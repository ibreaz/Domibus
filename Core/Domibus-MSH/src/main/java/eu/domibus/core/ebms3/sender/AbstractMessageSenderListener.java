package eu.domibus.core.ebms3.sender;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.telemetry.SpanAttributes;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.core.message.UserMessageDefaultService;
import eu.domibus.core.multitenancy.DomibusDomainException;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.MDCKey;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.telemetry.Spans;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageListener;
import java.time.Instant;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
public abstract class AbstractMessageSenderListener implements MessageListener {

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected MessageSenderService messageSenderService;

    @Autowired
    protected UserMessageDefaultService userMessageService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected DateUtilImpl dateUtil;

    @Override
    @MDCKey(cleanOnStart = true, cleanAllCustom = true)
    public void onMessage(final Message message) {
        final String scopeName = this.getClass().getPackageName();
        OpenTelemetry openTelemetry = GlobalOpenTelemetry.get();
        Tracer tracer = openTelemetry.getTracer(scopeName);

        Span exampleSpan = tracer.spanBuilder(SpanNames.PROCESS_JMS_MESSAGE).setSpanKind(SpanKind.CONSUMER).startSpan();

        try (Scope scope = exampleSpan.makeCurrent()) {
            String messageId = null;
            Long messageEntityId = null;

            String domainCode = null;
            try {
                messageId = message.getStringProperty(MessageConstants.MESSAGE_ID);
                messageEntityId = Long.valueOf(message.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID));
                domainCode = message.getStringProperty(MessageConstants.DOMAIN);
                exampleSpan.setAttribute(SpanAttributes.MESSAGE_ID, messageId)
                            .setAttribute(SpanAttributes.MESSAGE_ENTITY_ID, messageEntityId)
                            .setAttribute(SpanAttributes.DOMAIN_CODE, domainCode);
                Spans.stampCorrelationId(exampleSpan, message.getStringProperty(MessageConstants.REF_TO_MESSAGE_ID));
            } catch (final NumberFormatException nfe) {
                getLogger().trace("Error getting message properties", nfe);
                //This is ok, no delay has been set
            } catch (final JMSException e) {
                getLogger().error("Error processing JMS message", e);
            }
            if (StringUtils.isBlank(messageId)) {
                getLogger().error("Message ID is empty: could not send message");
                exampleSpan.setStatus(StatusCode.ERROR, "Message ID is empty: could not send message");
                return;
            }
            if (messageEntityId == null) {
                getLogger().error("Message entity ID is empty: could not send message");
                exampleSpan.setStatus(StatusCode.ERROR, "Message entity ID is empty: could not send message");
                return;
            }
            if (StringUtils.isBlank(domainCode)) {
                getLogger().error("Domain is empty: could not send message");
                exampleSpan.setStatus(StatusCode.ERROR, "Domain is empty: could not send message");
                return;
            }

            try {
                domainContextProvider.setCurrentDomainWithValidation(domainCode);
                exampleSpan.addEvent("domain.validated", Instant.now());
            } catch (DomibusDomainException ex) {
                getLogger().error("Invalid domain: [{}]", domainCode, ex);
                exampleSpan.setStatus(StatusCode.ERROR, "Invalid domain: [%s]".formatted(domainCode));
                return;
            }

            validateEnqueuedMessageDuration(message, messageId);
            exampleSpan.addEvent("enqueued.message.duration.validated", Instant.now());

            getLogger().putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
            getLogger().putMDC(DomibusLogger.MDC_MESSAGE_ENTITY_ID, String.valueOf(messageEntityId));
            getLogger().debug("Sending message ID [{}] for domain [{}]", messageId, domainCode);

            sendUserMessage(messageId, messageEntityId);
            exampleSpan.addEvent("message.sent", Instant.now());

            getLogger().debug("Finished sending message ID [{}] for domain [{}]", messageId, domainCode);
            exampleSpan.setStatus(StatusCode.OK);
        } catch (Throwable t) {
            exampleSpan.recordException(t);
            throw t;
        } finally {
            Spans.stampContext(exampleSpan);
            exampleSpan.end();
        }
    }

    protected void validateEnqueuedMessageDuration(Message message, String messageId) {
        if (getLogger().isDebugEnabled()) {
            getLogger().debug("Validating the enqueued duration for [{}]", messageId);

            Integer maxMinutesEnqueued = domibusPropertyProvider.getIntegerProperty(DOMIBUS_LOGGING_SEND_MESSAGE_ENQUEUED_MAX_MINUTES);
            if (maxMinutesEnqueued <= 0) {
                getLogger().debug("Maximum allowed time in minutes is currently ignored [{}]", maxMinutesEnqueued);
                return;
            }

            long timestamp = 0;
            try {
                timestamp = message.getJMSTimestamp();
            } catch (JMSException e) {
                getLogger().debug("Error getting the message JMS timestamp for [{}]", messageId, e);
            }

            if (timestamp > 0 && dateUtil.getDateMinutesAgo(maxMinutesEnqueued).getTime() > timestamp) {
                getLogger().warn("User message [{}] has been enqueued for more than the maximum allowed time of [{}] minutes", messageId, maxMinutesEnqueued);
            }
        }
    }

    public abstract DomibusLogger getLogger();

    public abstract void sendUserMessage(final String messageId, Long messageEntityId);
}
