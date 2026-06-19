
package eu.domibus.core.ebms3.sender.client;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.telemetry.SpanAttributes;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.LongHistogram;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.message.Message;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.xml.soap.SOAPMessage;
import javax.xml.ws.Dispatch;
import javax.xml.ws.WebServiceException;
import java.net.ConnectException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DISPATCHER_CACHEABLE;

/**
 * @author Christian Koch, Stefan Mueller
 * @since 3.0
 */
@Service
public class MSHDispatcher {

    public static final String MESSAGE_TYPE_IN = "MESSAGE_TYPE";
    public static final String MESSAGE_TYPE_OUT = "MESSAGE_TYPE_OUT";
    public static final String MESSAGE_HAS_ATTACHMENTS = "MESSAGE_HAS_ATTACHMENTS";
    public static final String MESSAGE_INBOUND = "org.apache.cxf.message.inbound";
    public static final String LOCAL_MSH_ENDPOINT = "local://localMSH";
    public static final String HEADER_DOMIBUS_MESSAGE_ID = "DOMIBUS-MESSAGE_ID";
    public static final String HEADER_DOMIBUS_SPLITTING_COMPRESSION = "DOMIBUS-SPLITTING-COMPRESSION";

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MSHDispatcher.class);

    @Autowired
    private DispatchClientProvider dispatchClientProvider;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    protected SecurityProfileService securityProfileService;

    @Timer(clazz = MSHDispatcher.class, value = "dispatch")
    @Counter(clazz = MSHDispatcher.class, value = "dispatch")
    public SOAPMessage dispatch(final SOAPMessage soapMessage,
                                String endpoint,
                                boolean hasAttachments,
                                final SecurityProfileConfiguration securityProfileConfiguration,
                                final LegConfiguration legConfiguration,
                                final String pModeKey) throws EbMS3Exception {
        final String scopeName = this.getClass().getPackageName();
        OpenTelemetry openTelemetry = GlobalOpenTelemetry.get();        //new

        Tracer tracer = openTelemetry.getTracer(scopeName);
        Meter meter = openTelemetry.getMeter(scopeName);
        LongCounter counter = meter.counterBuilder("example_counter").build();
        LongHistogram histogram = meter.histogramBuilder("super_timer").ofLongs().setUnit("ms").build();

        long startTime = System.currentTimeMillis();
        Span exampleSpan = tracer.spanBuilder(SpanNames.PROCESS_JMS_DISPATCH)
                .setSpanKind(SpanKind.CLIENT)
                .setAttribute(SpanAttributes.MESSAGE_ID, LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID))
                .startSpan();
        Context exampleContext = Context.current().with(exampleSpan);
        try (Scope scope = exampleSpan.makeCurrent()) {
            LOG.debug("Dispatching message to endpoint [{}]", endpoint);

            boolean cacheable = isDispatchClientCacheActivated();
            Domain domain = domainContextProvider.getCurrentDomain();
            final Dispatch<SOAPMessage> dispatch = dispatchClientProvider.getClient(
                    domain.getCode(),
                    endpoint,
                    hasAttachments,
                    securityProfileConfiguration,
                    pModeKey,
                    cacheable).get();

            final SOAPMessage result;
            Span httpSpan = tracer.spanBuilder(SpanNames.SEND_SOAP_OVER_HTTP)
                    .setSpanKind(SpanKind.CLIENT)
                    .setAttribute(SpanAttributes.RECEIVER_URL, endpoint)
                    .startSpan();
            try (Scope httpScope = httpSpan.makeCurrent()) {
                result = dispatch.invoke(soapMessage);
            } catch (final WebServiceException e) {
                httpSpan.recordException(e);
                httpSpan.setStatus(StatusCode.ERROR, e.getMessage());
                exampleSpan.recordException(e);
                Exception exception = e;
                if (e.getCause() instanceof ConnectException) {
                    exception = new WebServiceException("Error dispatching message to [" + endpoint + "]: possible reason is that the receiver is not available", e);
                }
                if (e.getCause() instanceof SoapFault &&
                        e.getCause().getCause() instanceof WSSecurityException) {
                    throw EbMS3ExceptionBuilder.getInstance()
                            .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0103)
                            .message("Security Error dispatching message to " + endpoint)
                            .cause(exception)
                            .mshRole(MSHRole.SENDING)
                            .build();
                }
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0005)
                        .message("Error dispatching message to " + endpoint)
                        .cause(exception)
                        .mshRole(MSHRole.SENDING)
                        .build();
            } finally {
                httpSpan.end();
            }
            return result;
        } finally {
            exampleSpan.end();
        }
    }

    public SOAPMessage dispatchLocal(final UserMessage userMessage, final SOAPMessage soapMessage, LegConfiguration legConfiguration) throws EbMS3Exception {
        Domain currentDomain = domainContextProvider.getCurrentDomain();
        String endpoint = LOCAL_MSH_ENDPOINT;

        final Dispatch<SOAPMessage> dispatch = dispatchClientProvider.getLocalClient(currentDomain.getCode(), endpoint);

        Map<String, List<String>> headers = new HashMap<>();
        headers.put(HEADER_DOMIBUS_MESSAGE_ID, Arrays.asList(userMessage.getMessageId()));
        headers.put(DomainContextProvider.HEADER_DOMIBUS_DOMAIN, Arrays.asList(currentDomain.getCode()));
        if (legConfiguration.getSplitting() != null && legConfiguration.getSplitting().getCompression()) {
            headers.put(HEADER_DOMIBUS_SPLITTING_COMPRESSION, Arrays.asList("true"));

        }
        dispatch.getRequestContext().put(Message.PROTOCOL_HEADERS, headers);

        final SOAPMessage result;
        try {
            result = dispatch.invoke(soapMessage);
        } catch (final WebServiceException e) {
            Exception exception = e;
            if (e.getCause() instanceof ConnectException) {
                exception = new WebServiceException("Error dispatching message to [" + endpoint + "]: possible reason is that the receiver is not available", e);
            }
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0005)
                    .message("Error dispatching message to " + endpoint)
                    .refToMessageId(userMessage.getMessageId())
                    .cause(exception)
                    .mshRole(MSHRole.SENDING)
                    .build();
        }
        return result;
    }

    protected boolean isDispatchClientCacheActivated() {
        return domibusPropertyProvider.getBooleanProperty(DOMIBUS_DISPATCHER_CACHEABLE);
    }

}

