package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.test.common.PKIUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.MessageImpl;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that {@link VerifiedSecurityResultsProvider} reads the verified signatures and their certificates from the results
 * WSS4J publishes on the CXF message, and nothing else.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class VerifiedSecurityResultsProviderTest {

    private final PKIUtil pkiUtil = new PKIUtil();

    private final VerifiedSecurityResultsProvider verifiedSecurityResultsProvider = new VerifiedSecurityResultsProvider();

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
    }

    @Test
    void noVerifiedSignatureWhenWss4jPublishedNoResults() {
        SoapMessage message = new SoapMessage(new MessageImpl());

        assertTrue(verifiedSecurityResultsProvider.getVerifiedSignatureResults(message).isEmpty());
    }

    @Test
    void returnsOnlyTheSignatureResults() {
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        WSSecurityEngineResult encryptionResult = new WSSecurityEngineResult(WSConstants.ENCR);
        SoapMessage message = messageWithResults(signatureResult, encryptionResult);

        List<WSSecurityEngineResult> verifiedSignatureResults = verifiedSecurityResultsProvider.getVerifiedSignatureResults(message);

        assertEquals(Collections.singletonList(signatureResult), verifiedSignatureResults);
    }

    @Test
    void returnsEverySignatureWss4jVerified() {
        WSSecurityEngineResult firstSignatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        WSSecurityEngineResult secondSignatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        SoapMessage message = messageWithResults(firstSignatureResult, secondSignatureResult);

        List<WSSecurityEngineResult> verifiedSignatureResults = verifiedSecurityResultsProvider.getVerifiedSignatureResults(message);

        assertEquals(Arrays.asList(firstSignatureResult, secondSignatureResult), verifiedSignatureResults);
    }

    @Test
    void signingCertificateChainIsTheChainOfTheVerifiedSignature() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        X509Certificate issuerCertificate = pkiUtil.createCertificate(BigInteger.TWO, null);
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_X509_CERTIFICATES, new X509Certificate[]{signingCertificate, issuerCertificate});
        signatureResult.put(WSSecurityEngineResult.TAG_X509_CERTIFICATE, signingCertificate);

        assertEquals(Arrays.asList(signingCertificate, issuerCertificate), verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult));
    }

    @Test
    void signingCertificateAloneWhenNoChainIsAvailable() throws Exception {
        X509Certificate signingCertificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        signatureResult.put(WSSecurityEngineResult.TAG_X509_CERTIFICATE, signingCertificate);

        assertEquals(Collections.singletonList(signingCertificate), verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult));
    }

    @Test
    void noCertificateChainWhenTheSignatureWasNotMadeWithACertificate() {
        WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);

        assertTrue(verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult).isEmpty());
    }

    /**
     * Builds a CXF message carrying the given results the way {@code WSS4JInInterceptor} publishes them.
     */
    private SoapMessage messageWithResults(WSSecurityEngineResult... engineResults) {
        Map<Integer, List<WSSecurityEngineResult>> actionResults = new HashMap<>();
        for (WSSecurityEngineResult engineResult : engineResults) {
            Integer action = (Integer) engineResult.get(WSSecurityEngineResult.TAG_ACTION);
            actionResults.computeIfAbsent(action, key -> new ArrayList<>()).add(engineResult);
        }
        WSHandlerResult handlerResult = new WSHandlerResult(null, Arrays.asList(engineResults), actionResults);

        SoapMessage message = new SoapMessage(new MessageImpl());
        message.put(WSHandlerConstants.RECV_RESULTS, Collections.singletonList(handlerResult));
        return message;
    }
}
