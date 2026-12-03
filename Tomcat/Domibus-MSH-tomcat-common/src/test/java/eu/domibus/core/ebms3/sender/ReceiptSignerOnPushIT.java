package eu.domibus.core.ebms3.sender;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import org.apache.wss4j.common.crypto.Merlin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.security.KeyStore;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F4 on the back channel of a pushed user message: the receipt acknowledges the message
 * only when it is signed by the party the message was sent to.
 * <p>
 * The user message is signed by the blue access point and pushed through the real CXF client chain to a stub playing
 * the red access point. The stub answers with a receipt that is genuinely signed, so WSS4J verifies it and the
 * certificate it was verified with reaches the authorization of the response sender:
 * <ul>
 *   <li>signed by red, the party the message was sent to, the receipt goes on to the reliability check and the message
 *       is acknowledged;</li>
 *   <li>signed by blue, a certificate that is trusted but is not the one of red, the receipt is rejected before the
 *       reliability check and the message is not acknowledged. This stands for any trusted partner answering in the
 *       place of the recipient;</li>
 *   <li>signed by blue in a SOAP 1.1 envelope, the receipt is rejected too: an envelope that is not SOAP 1.2 is not
 *       accepted, whatever WSS4J verified in it.</li>
 * </ul>
 * The reliability checker is the mock of the test context and accepts any receipt it is given, so what is tested here is
 * the signer of the receipt alone. The content checks of the receipt are tested in the {@code ReliabilityCheckerF4*}
 * unit tests.
 * <p>
 * The test configuration disables the trust verification of the certificate of signals, and with it the authorization of
 * their sender. This test enables it, which is the default of a Domibus installation.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@WireMockTest
class ReceiptSignerOnPushIT extends AbstractPushToStubbedReceiverIT {

    private static final String SOAP_11_NS = "http://schemas.xmlsoap.org/soap/envelope/";

    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";

    /** The party the message is sent to: its private key is in the keystore of the test configuration. */
    private static final String RECIPIENT_ALIAS = "red_gw";

    /** A certificate that is trusted, but is not the one of the party the message is sent to. */
    private static final String OTHER_TRUSTED_ALIAS = "blue_gw";

    /** The code Domibus reports a refused authorization with. */
    private static final String AUTHORIZATION_REFUSED = "A0001";

    @Autowired
    private MultiDomainCryptoService multiDomainCryptoService;

    private String signalTrustValidationBeforeTest;

    @BeforeEach
    void enableTheTrustVerificationOfSignals() {
        signalTrustValidationBeforeTest = domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING);
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING, "true");
    }

    @AfterEach
    void restoreTheTrustVerificationOfSignals() {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_SENDER_TRUST_VALIDATION_SIGNAL_SYNC_ONRECEIVING, signalTrustValidationBeforeTest);
    }

    @Test
    void receiptSignedByThePartyTheMessageWasSentToIsAccepted(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        when(reliabilityChecker.check(any(), any(), any(), any(), any())).thenReturn(ReliabilityChecker.CheckResult.OK);

        pushUserMessage(receiptSignedBy(RECIPIENT_ALIAS), 200, wireMockRuntimeInfo);

        assertNull(dispatchFailure.get(), "The receipt signed by the recipient must pass WS-Security");
        assertNotNull(dispatchResponse.get());
        verify(reliabilityChecker).check(any(), any(), any(), any(), any());
        verify(reliabilityChecker, never()).handleEbms3Exception(any(), any());
        assertMessageStatus(MessageStatus.ACKNOWLEDGED);
    }

    @Test
    void receiptSignedByAnotherTrustedPartyIsRejected(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        when(reliabilityChecker.check(any(), any(), any(), any(), any())).thenReturn(ReliabilityChecker.CheckResult.OK);

        pushUserMessage(receiptSignedBy(OTHER_TRUSTED_ALIAS), 200, wireMockRuntimeInfo);

        assertNull(dispatchFailure.get(), "The receipt is signed with a trusted certificate: WS-Security accepts it");
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(reportedError.capture(), any());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0004, reportedError.getValue().getEbMS3ErrorCode(),
                "F4: a receipt signed by a party other than the one the message was sent to must be rejected");
        assertTrue(reportedError.getValue().getMessage().contains(AUTHORIZATION_REFUSED), "Unexpected error: " + reportedError.getValue().getMessage());
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    @Test
    void receiptSignedByAnotherTrustedPartyInSoap11EnvelopeIsRejected(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        when(reliabilityChecker.check(any(), any(), any(), any(), any())).thenReturn(ReliabilityChecker.CheckResult.OK);

        pushUserMessage(soap11ReceiptWithSoap12RoleSignedBy(OTHER_TRUSTED_ALIAS), 200, wireMockRuntimeInfo);

        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    /**
     * Builds a receipt and signs its ebMS header and SOAP body, the parts the security profile requires, with the
     * private key of the given alias.
     */
    private String receiptSignedBy(String signerAlias) throws Exception {
        Document document = parse(receiptInSoap12Envelope());
        signWithAKeyOfTheTestKeystore(document, signerAlias);
        return serialize(document);
    }

    /**
     * Builds the same receipt in a SOAP 1.1 envelope, signed with the private key of the given alias.
     */
    private String soap11ReceiptWithSoap12RoleSignedBy(String signerAlias) throws Exception {
        String envelope = "<s11:Envelope xmlns:s11=\"" + SOAP_11_NS + "\" xmlns:s12=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<s11:Header>"
                + "<eb:Messaging>" + receipt() + "</eb:Messaging>"
                + "</s11:Header>"
                + "<s12:Body/>"
                + "<s11:Body/>"
                + "</s11:Envelope>";
        Document document = parse(envelope);
        signWithAKeyOfTheTestKeystore(document, signerAlias);
        Element securityHeader = (Element) document.getElementsByTagNameNS(WSSE_NS, "Security").item(0);
        securityHeader.setAttributeNS(SOAP_NS, "s12:role", "urn:another-role");
        return serialize(document);
    }

    private void signWithAKeyOfTheTestKeystore(Document envelope, String signerAlias) throws Exception {
        // the keys of the test keystore are protected with the password the test configuration gives for private keys
        String privateKeyPassword = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD);
        sign(envelope, testKeystoreCrypto(), signerAlias, privateKeyPassword);
    }

    /**
     * The keystore of the test configuration holds the private keys of both the blue and the red access points, which
     * lets the test sign a receipt as either.
     */
    private Merlin testKeystoreCrypto() {
        KeyStore keyStore = multiDomainCryptoService.getKeyStore(domainContextProvider.getCurrentDomain());
        Merlin crypto = new Merlin();
        crypto.setKeyStore(keyStore);
        return crypto;
    }
}
