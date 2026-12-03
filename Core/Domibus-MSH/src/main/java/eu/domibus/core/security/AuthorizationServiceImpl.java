package eu.domibus.core.security;

import com.google.common.collect.Lists;
import eu.domibus.api.authorization.AuthorizationService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import java.security.cert.X509Certificate;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING;

/**
 * @author Thomas Dussart
 * @since 4.1
 * <p>
 * Authorization service that will extract data from the SoapMessage before delegating the authorization
 * call to the configured SPI.
 */
@Component
public class AuthorizationServiceImpl {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AuthorizationServiceImpl.class);

    @Autowired
    private CertificateService certificateService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private AuthorizationService authorizationService;


    public void authorizePullRequest(SOAPMessage request, String mpcValue, SecurityProfile securityProfile) throws EbMS3Exception {
        if (!isAuthorizationEnabled(request, DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)) {
            return;
        }
        final CertificateTrust certificateTrust = getCertificateTrust(request);
        authorizationService.authorize(certificateTrust.getTrustChain(), certificateTrust.getSigningCertificate(), mpcValue, securityProfile);
    }

    public void authorizeUserMessage(SOAPMessage request, UserMessage userMessage, SecurityProfile securityProfile) throws EbMS3Exception {
        if (!isAuthorizationEnabled(request, DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)) {
            return;
        }
        final CertificateTrust certificateTrust = getCertificateTrust(request);

        authorizationService.authorize(certificateTrust.getTrustChain(), certificateTrust.getSigningCertificate(),
                userMessage, securityProfile);
    }

    /**
     * Authorizes the sender of a signal (a receipt or an error) that came back as the response to a user message this
     * access point sent: the signal must be signed by the party the user message was sent to.
     * <p>
     * The certificate of the signer of a response is verified and published when
     * {@code domibus.sender.trust.validation.signal.sync.onreceiving} is enabled, so the sender of the response is
     * authorized under that property.
     *
     * @param signal          the SOAP message carrying the signal
     * @param sentUserMessage the user message the signal refers to
     * @param securityProfile the security profile of the signal
     * @throws EbMS3Exception when the signal is not signed by the party the user message was sent to
     * @see #authorizeSignalSender(SOAPMessage, UserMessage, SecurityProfile, String)
     */
    public void authorizeSynchronousSignalSender(SOAPMessage signal, UserMessage sentUserMessage, SecurityProfile securityProfile) throws EbMS3Exception {
        authorizeSignalSender(signal, sentUserMessage, securityProfile, DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
    }

    /**
     * Authorizes the sender of a signal (a receipt or an error) that the MSH endpoint received as a request, on its own
     * connection, about a user message this access point sent: the signal must be signed by the party the user message
     * was sent to. Such signals are the receipt of a pulled message, the receipt received for a pushed message outside
     * the response to it, and the error about a Split and Join source message.
     * <p>
     * The certificate of the signer of a request is verified and published when
     * {@code domibus.sender.trust.validation.onreceiving} is enabled, so the sender of the signal is authorized under
     * that property and not under the one of the synchronous signals.
     *
     * @param signal          the SOAP message carrying the signal
     * @param sentUserMessage the user message the signal refers to
     * @param securityProfile the security profile of the signal
     * @throws EbMS3Exception when the signal is not signed by the party the user message was sent to
     * @see #authorizeSignalSender(SOAPMessage, UserMessage, SecurityProfile, String)
     */
    public void authorizeAsynchronousSignalSender(SOAPMessage signal, UserMessage sentUserMessage, SecurityProfile securityProfile) throws EbMS3Exception {
        authorizeSignalSender(signal, sentUserMessage, securityProfile, DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
    }

    /**
     * Authorizes the sender of a signal about a user message that this access point sent: the signal must be signed by
     * the party the user message was sent to. Any other party, even a trusted one, is not entitled to acknowledge that
     * message or to report an error about it.
     * <p>
     * The certificate is the one WSS4J verified the signature of the signal with, published on the signal after the
     * verification. The signal is not authorized when the trust verification of its kind of signal is disabled, or when
     * the signal has no security: as for a user message, there is then no verified certificate to authorize.
     * <p>
     * An authorization failure is thrown as it is; on the public methods of this class,
     * {@link AuthorizationServiceInterceptor} converts it into the ebMS error to report, as for the other
     * authorizations.
     *
     * @param trustValidationPropertyName the property under which the certificate of this kind of signal is verified
     *                                    and published
     */
    private void authorizeSignalSender(SOAPMessage signal, UserMessage sentUserMessage, SecurityProfile securityProfile, String trustValidationPropertyName) {
        if (!isAuthorizationEnabled(signal, trustValidationPropertyName)) {
            return;
        }
        final CertificateTrust certificateTrust = getCertificateTrust(signal);

        authorizationService.authorizeSignalSender(certificateTrust.getTrustChain(), certificateTrust.getSigningCertificate(),
                sentUserMessage, securityProfile);
    }

    /**
     * Tells whether the sender of the message must be authorized: the trust verification of its kind of message is
     * enabled, and the message was secured.
     *
     * @param trustValidationPropertyName the property that enables the trust verification of the sender certificate for
     *                                    this kind of message; the certificate is only published on the message when it
     *                                    is enabled
     */
    private boolean isAuthorizationEnabled(SOAPMessage request, String trustValidationPropertyName) {
        if (!domibusPropertyProvider.getBooleanProperty(trustValidationPropertyName)) {
            LOG.debug("No trust verification of sending certificate: [{}] is disabled", trustValidationPropertyName);
            return false;
        }
        final CertificateExchangeType certificateExchangeType = getCertificateExchangeTypeFromSoapMessage(request);
        if (CertificateExchangeType.NONE.equals(certificateExchangeType)) {
            LOG.debug("Message has no security configured, skipping authorization");
            return false;
        }
        return true;
    }

    private CertificateTrust getCertificateTrust(SOAPMessage request) {
        final List<X509Certificate> x509Certificates = getCertificatesFromSoapMessage(request);
        X509Certificate leafCertificate = (X509Certificate) certificateService.extractLeafCertificateFromChain(x509Certificates);
        final List<X509Certificate> signingCertificateTrustChain = Lists.newArrayList(x509Certificates);
        signingCertificateTrustChain.remove(leafCertificate);
        return new CertificateTrust(leafCertificate, signingCertificateTrustChain);
    }

    private List<X509Certificate> getCertificatesFromSoapMessage(SOAPMessage request) {
        String certificateChainValue;
        try {
            certificateChainValue = (String) request.getProperty(CertificateExchangeType.getValue());
        } catch (SOAPException e) {
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, String.
                    format("At this stage, the property:[%s] of the soap message should contain a certificate", CertificateExchangeType.getValue()), e);
        }
        return certificateService.deserializeCertificateChainFromPemFormat(certificateChainValue, null);

    }

    private CertificateExchangeType getCertificateExchangeTypeFromSoapMessage(SOAPMessage request) {
        String certificateExchangeTypeValue;
        try {
            certificateExchangeTypeValue = (String) request.getProperty(CertificateExchangeType.getKey());
        } catch (SOAPException e) {
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, String.
                    format("At this stage, the property:[%s] of the soap message should contain a certificate", CertificateExchangeType.getValue()), e);
        }

        if (certificateExchangeTypeValue == null) {
            // the verification of the sender certificate did not publish its outcome: the sender cannot be authorized
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, String.
                    format("At this stage, the property:[%s] of the soap message should tell how the certificate was exchanged", CertificateExchangeType.getKey()));
        }
        try {
            return CertificateExchangeType.valueOf(certificateExchangeTypeValue);
        } catch (IllegalArgumentException e) {
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, String.format("Invalid certificate exchange type:[%s]", certificateExchangeTypeValue), e);
        }
    }

}
