package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Gives access to what WSS4J verified and decrypted on an incoming message.
 * <p>
 * Security decisions about an incoming message (who signed it, what the signature covers, what was encrypted) must be
 * based on what WSS4J verified, not on a separate reading of the raw SOAP envelope: an envelope can be built so that
 * the two differ. WSS4J publishes its results on the CXF message once {@code WSS4JInInterceptor} has run, so this
 * provider can only be used after that interceptor.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service
public class VerifiedSecurityResultsProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(VerifiedSecurityResultsProvider.class);

    /**
     * Returns the results of the signatures that WSS4J verified in the security header of the given message.
     *
     * @param message the incoming CXF message, after {@code WSS4JInInterceptor} has processed it
     * @return one result per verified signature; empty when WSS4J has not run or verified no signature
     */
    public List<WSSecurityEngineResult> getVerifiedSignatureResults(SoapMessage message) {
        final List<WSSecurityEngineResult> verifiedSignatureResults = getResults(message, WSConstants.SIGN);
        LOG.debug("WSS4J verified [{}] signature(s) for the message", verifiedSignatureResults.size());
        return verifiedSignatureResults;
    }

    /**
     * Returns the certificate chain WSS4J verified the given signature with.
     *
     * @param verifiedSignatureResult the result of a signature verified by WSS4J
     * @return the certificate chain, signing certificate first; empty when the signature was not verified with a
     * certificate (for example with a bare public key), in which case it does not identify a sender
     */
    public List<X509Certificate> getSigningCertificateChain(WSSecurityEngineResult verifiedSignatureResult) {
        final X509Certificate[] certificateChain = (X509Certificate[]) verifiedSignatureResult.get(WSSecurityEngineResult.TAG_X509_CERTIFICATES);
        if (certificateChain != null && certificateChain.length > 0) {
            return Arrays.asList(certificateChain);
        }

        final X509Certificate signingCertificate = (X509Certificate) verifiedSignatureResult.get(WSSecurityEngineResult.TAG_X509_CERTIFICATE);
        if (signingCertificate != null) {
            return Collections.singletonList(signingCertificate);
        }

        LOG.debug("The verified signature was not made with a certificate");
        return Collections.emptyList();
    }

    /**
     * Returns the references to the message parts that the given verified signature covers: the elements and the
     * attachments WSS4J actually checked the digests of.
     *
     * @param verifiedSignatureResult the result of a signature verified by WSS4J
     * @return the signed data references; empty when the result carries none
     */
    public List<WSDataRef> getSignedDataReferences(WSSecurityEngineResult verifiedSignatureResult) {
        return getDataReferences(verifiedSignatureResult);
    }

    /**
     * Returns the references to the message parts that WSS4J decrypted: elements and attachments. A part that is only
     * named by an encryption element somewhere in the envelope, but that WSS4J did not decrypt, is not among them.
     *
     * @param message the incoming CXF message, after {@code WSS4JInInterceptor} has processed it
     * @return the decrypted data references; empty when WSS4J has not run or decrypted nothing
     */
    public List<WSDataRef> getDecryptedDataReferences(SoapMessage message) {
        final List<WSDataRef> decryptedDataReferences = new ArrayList<>();
        for (WSSecurityEngineResult decryptionResult : getResults(message, WSConstants.ENCR)) {
            decryptedDataReferences.addAll(getDataReferences(decryptionResult));
        }
        LOG.debug("WSS4J decrypted [{}] part(s) of the message", decryptedDataReferences.size());
        return decryptedDataReferences;
    }

    /**
     * Returns the results WSS4J published on the message for the given action ({@code WSConstants.SIGN},
     * {@code WSConstants.ENCR}).
     */
    private List<WSSecurityEngineResult> getResults(SoapMessage message, int action) {
        @SuppressWarnings("unchecked")
        final List<WSHandlerResult> handlerResults = (List<WSHandlerResult>) message.get(WSHandlerConstants.RECV_RESULTS);
        if (handlerResults == null) {
            LOG.debug("WSS4J published no results for the message");
            return Collections.emptyList();
        }

        final List<WSSecurityEngineResult> results = new ArrayList<>();
        for (WSHandlerResult handlerResult : handlerResults) {
            final List<WSSecurityEngineResult> actionResults = handlerResult.getActionResults().get(action);
            if (actionResults != null) {
                results.addAll(actionResults);
            }
        }
        return results;
    }

    private List<WSDataRef> getDataReferences(WSSecurityEngineResult result) {
        @SuppressWarnings("unchecked")
        final List<WSDataRef> dataReferences = (List<WSDataRef>) result.get(WSSecurityEngineResult.TAG_DATA_REF_URIS);
        if (dataReferences == null) {
            return Collections.emptyList();
        }
        return dataReferences;
    }
}
