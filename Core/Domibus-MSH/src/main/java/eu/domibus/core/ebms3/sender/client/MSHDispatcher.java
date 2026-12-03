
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
import eu.domibus.core.certificate.CertificateValidityPeriodFailureFinder;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.metrics.Counter;
import eu.domibus.core.metrics.Timer;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.Dispatch;
import jakarta.xml.ws.WebServiceException;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.message.Message;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.security.cert.CertificateException;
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

    @Autowired
    private CertificateValidityPeriodFailureFinder certificateValidityPeriodFailureFinder;

    @Timer(clazz = MSHDispatcher.class, value = "dispatch")
    @Counter(clazz = MSHDispatcher.class, value = "dispatch")
    public SOAPMessage dispatch(final SOAPMessage soapMessage,
                                String endpoint,
                                boolean hasAttachments,
                                final SecurityProfileConfiguration securityProfileConfiguration,
                                final LegConfiguration legConfiguration,
                                final String pModeKey) throws EbMS3Exception {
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
        try {
            result = dispatch.invoke(soapMessage);
        } catch (final WebServiceException e) {
            Exception exception = e;
            if (e.getCause() instanceof ConnectException) {
                exception = new WebServiceException("Error dispatching message to [" + endpoint + "]: possible reason is that the receiver is not available", e);
            }
            if (e.getCause() instanceof SoapFault &&
                    e.getCause().getCause() instanceof WSSecurityException) {
                final WSSecurityException wsSecurityException = (WSSecurityException) e.getCause().getCause();
                final CertificateException validityPeriodFailure = certificateValidityPeriodFailureFinder.findCertificateValidityPeriodFailure(wsSecurityException);
                if (validityPeriodFailure != null) {
                    throw getResponseCertificateOutsideItsValidityPeriodException(endpoint, validityPeriodFailure, exception);
                }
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
        }
        return result;
    }

    /**
     * Builds the error for a response that WSS4J rejected because the certificate it is signed with, or a certificate
     * of its chain, has expired or is not yet valid.
     * <p>
     * WSS4J reports such a certificate as an invalid signature or as a failed certificate path, depending on how the
     * certificate is trusted, and neither says what the administrator has to do. The error names the cause and the
     * date, under {@code EBMS_0101}, and the same is written to the log. It is recorded for the message in this access
     * point and is not sent to the other one, so it can carry the date.
     *
     * @param endpoint              the endpoint the message was dispatched to, which the response came from
     * @param validityPeriodFailure the cause that reports the validity period
     * @param dispatchFailure       what the dispatch failed with, kept as the cause of the error
     * @return the error to record for the message
     */
    private EbMS3Exception getResponseCertificateOutsideItsValidityPeriodException(String endpoint, CertificateException validityPeriodFailure, Exception dispatchFailure) {
        final String validityPeriodProblem = certificateValidityPeriodFailureFinder.describeCertificateValidityPeriodFailure(validityPeriodFailure);
        // The cause and the date come first: the detail of an error is stored shortened, and the address of an endpoint
        // can be long enough to push whatever follows it out of what is kept.
        final String errorDetail = "The certificate the response is signed with, or a certificate of its chain, " + validityPeriodProblem
                + ": the response from [" + endpoint + "] cannot be accepted";
        // the detail holds the endpoint, which is configuration data: it is logged as an argument, not as the pattern
        LOG.error("{}", errorDetail, dispatchFailure);
        return EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0101)
                .message(errorDetail)
                .cause(dispatchFailure)
                .mshRole(MSHRole.SENDING)
                .build();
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

