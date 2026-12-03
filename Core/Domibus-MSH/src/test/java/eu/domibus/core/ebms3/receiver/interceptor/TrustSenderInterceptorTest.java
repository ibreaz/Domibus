package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.model.MessageType;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.sender.interceptor.SoapInterceptorTest;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.test.common.PKIUtil;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.interceptor.Interceptor;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.bus.managers.PhaseManagerImpl;
import org.apache.cxf.staxutils.StaxUtils;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.str.STRParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Document;

import jakarta.xml.bind.JAXBContext;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigInteger;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static org.apache.wss4j.common.ConfigurationConstants.SIG_SUBJECT_CERT_CONSTRAINTS;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.0
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "unchecked"})
@ExtendWith(MockitoExtension.class)
public class TrustSenderInterceptorTest extends SoapInterceptorTest {

    @Mock
    CertificateService certificateService;

    @Mock
    protected JAXBContext jaxbContextEBMS;

    @Mock
    VerifiedSecurityResultsProvider verifiedSecurityResultsProvider;

    @Mock
    Wss4JMultiDomainCryptoProvider wss4JMultiDomainCryptoProvider;

    @Mock
    PModeProvider pModeProvider;

    @InjectMocks
    TrustSenderInterceptor trustSenderInterceptor;

    PKIUtil pkiUtil = new PKIUtil();

    private static final String SENDER_CERT_SUBJECT_EXPRESSION = ".*";

    private static final String SENDER_PARTY_NAME = "domibus-blue";

    private static final String MESSAGE_ID = "message-id";

    private static final String SERIALIZED_CHAIN = "serialized-certificate-chain";

    /**
     * Before WSS4J has verified the signature, the interceptor neither validates nor publishes any certificate: it only
     * schedules the validation for later in the chain.
     */
    @Test
    public void testHandleMessageSchedulesTheCertificateValidation() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(true);

        trustSenderInterceptor.handleMessage(soapMessage);

        Assertions.assertTrue(isCertificateValidationScheduled(soapMessage), "The certificate validation should be scheduled for after WSS4J");
        Assertions.assertNull(soapMessage.get(CertificateExchangeType.getValue()), "No certificate should be published before WSS4J has verified the signature");
        verify(certificateService, never()).isCertificateChainValid(anyList());
        verifyNoInteractions(verifiedSecurityResultsProvider);
    }

    /**
     * Whether a message is secured is not decided before WSS4J has processed it, on a reading of the envelope that can
     * differ from the one of WSS4J: the validation is scheduled also when no security header is found in the envelope,
     * and nothing is published about the security of the message yet.
     */
    @Test
    public void testHandleMessageSchedulesTheCertificateValidationForAnEnvelopeWithoutSecurityHeader() throws Exception {
        Document envelopeWithoutSecurityHeader = StaxUtils.read(new StringReader(
                "<env:Envelope xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\"><env:Header/><env:Body/></env:Envelope>"));
        SoapMessage soapMessage = getSoapMessageForDom(envelopeWithoutSecurityHeader);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(true);

        trustSenderInterceptor.handleMessage(soapMessage);

        Assertions.assertTrue(isCertificateValidationScheduled(soapMessage), "The certificate validation should be scheduled for after WSS4J");
        Assertions.assertNull(soapMessage.get(CertificateExchangeType.getKey()), "Whether the message is secured must not be decided before WSS4J has processed it");
        verifyNoInteractions(verifiedSecurityResultsProvider);
    }

    /**
     * Runs the real CXF chain with a stand-in for WSS4J: whatever the order in which the two interceptors are added,
     * the certificate is validated and published only after WSS4J has run.
     */
    @Test
    public void testCertificateValidationRunsAfterWss4j() throws Exception {
        assertCertificateIsPublishedAfterWss4j(true);
        assertCertificateIsPublishedAfterWss4j(false);
    }

    private void assertCertificateIsPublishedAfterWss4j(boolean trustSenderInterceptorAddedFirst) throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        PhaseInterceptorChain interceptorChain = new PhaseInterceptorChain(new PhaseManagerImpl().getInPhases());
        soapMessage.setInterceptorChain(interceptorChain);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(true);
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        final List<String> events = new ArrayList<>();
        // stands in for WSS4JInInterceptor: same id and phase; "verifies" the signature when it runs
        AbstractSoapInterceptor wss4jStandIn = new AbstractSoapInterceptor(WSS4JInInterceptor.class.getName(), Phase.PRE_PROTOCOL) {
            @Override
            public void handleMessage(SoapMessage message) throws Fault {
                events.add("wss4j");
                when(verifiedSecurityResultsProvider.getVerifiedSignatureResults(message)).thenReturn(Collections.singletonList(signatureResult));
                when(verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult)).thenReturn(Collections.singletonList(certificate));
            }
        };
        when(certificateService.serializeCertificateChainIntoPemFormat(anyList())).thenAnswer(invocation -> {
            events.add("certificate published");
            return SERIALIZED_CHAIN;
        });

        if (trustSenderInterceptorAddedFirst) {
            interceptorChain.add(trustSenderInterceptor);
            interceptorChain.add(wss4jStandIn);
        } else {
            interceptorChain.add(wss4jStandIn);
            interceptorChain.add(trustSenderInterceptor);
        }
        interceptorChain.doIntercept(soapMessage);

        Assertions.assertEquals(Arrays.asList("wss4j", "certificate published"), events,
                "The sender certificate must be published only after WSS4J has verified the signature");
        Assertions.assertEquals(SERIALIZED_CHAIN, soapMessage.get(CertificateExchangeType.getValue()));
    }

    @Test
    public void testValidateVerifiedSenderCertificatePublishesTheVerifiedChain() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final WSSecurityEngineResult signatureResult = verifiedSignature(soapMessage, certificate);
        signatureResult.put(WSSecurityEngineResult.TAG_X509_REFERENCE_TYPE, STRParser.REFERENCE_TYPE.DIRECT_REF);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.isCertificateChainValid(Collections.singletonList(certificate))).thenReturn(true);
        when(certificateService.serializeCertificateChainIntoPemFormat(Collections.singletonList(certificate))).thenReturn(SERIALIZED_CHAIN);

        trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID);

        Assertions.assertEquals(SERIALIZED_CHAIN, soapMessage.get(CertificateExchangeType.getValue()),
                "The chain WSS4J verified the signature with should be published for the authorization");
        Assertions.assertEquals(CertificateExchangeType.BINARY_SECURITY_TOKEN.name(), soapMessage.get(CertificateExchangeType.getKey()));
        verify(certificateService).isCertificateChainValid(Collections.singletonList(certificate));
    }

    @Test
    public void testValidateVerifiedSenderCertificateForOtherReferenceTypes() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final WSSecurityEngineResult signatureResult = verifiedSignature(soapMessage, certificate);
        signatureResult.put(WSSecurityEngineResult.TAG_X509_REFERENCE_TYPE, STRParser.REFERENCE_TYPE.ISSUER_SERIAL);
        when(certificateService.serializeCertificateChainIntoPemFormat(anyList())).thenReturn(SERIALIZED_CHAIN);

        trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID);

        Assertions.assertEquals(CertificateExchangeType.KEY_INFO.name(), soapMessage.get(CertificateExchangeType.getKey()));
    }

    @Test
    void testSenderTrustFault() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        verifiedSignature(soapMessage, certificate);
        when(certificateService.isCertificateChainValid(anyList())).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);

        Assertions.assertThrows(Fault.class,
                () -> trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID));
    }

    @Test
    public void testSenderTrustNoSenderVerification() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        verifiedSignature(soapMessage, certificate);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(false);
        when(certificateService.serializeCertificateChainIntoPemFormat(anyList())).thenReturn(SERIALIZED_CHAIN);

        trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID);

        verify(certificateService, never()).isCertificateChainValid(anyList());
        Assertions.assertEquals(SERIALIZED_CHAIN, soapMessage.get(CertificateExchangeType.getValue()),
                "The verified chain is still published for the authorization when its validation is disabled");
    }

    /**
     * A message is without security when WSS4J verified no signature for it, whatever its envelope looks like: there is
     * then no sender certificate to validate or to publish, and the message is published as one without security, whose
     * sender is not authorized. Whether a message may come without a signature is not decided here.
     */
    @Test
    public void testValidateVerifiedSenderCertificateWithoutVerifiedSignaturePublishesAMessageWithoutSecurity() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(verifiedSecurityResultsProvider.getVerifiedSignatureResults(soapMessage)).thenReturn(Collections.emptyList());

        trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID);

        Assertions.assertEquals(CertificateExchangeType.NONE.name(), soapMessage.get(CertificateExchangeType.getKey()));
        Assertions.assertNull(soapMessage.get(CertificateExchangeType.getValue()));
        verify(certificateService, never()).isCertificateChainValid(anyList());
    }

    @Test
    public void testValidateVerifiedSenderCertificateWithMoreThanOneVerifiedSignature() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final WSSecurityEngineResult firstSignatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        final WSSecurityEngineResult secondSignatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        when(verifiedSecurityResultsProvider.getVerifiedSignatureResults(soapMessage)).thenReturn(Arrays.asList(firstSignatureResult, secondSignatureResult));

        Assertions.assertThrows(Fault.class,
                () -> trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID));
        Assertions.assertNull(soapMessage.get(CertificateExchangeType.getValue()));
    }

    @Test
    public void testValidateVerifiedSenderCertificateWhenSignatureWasNotMadeWithACertificate() throws Exception {
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        final WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        when(verifiedSecurityResultsProvider.getVerifiedSignatureResults(soapMessage)).thenReturn(Collections.singletonList(signatureResult));
        when(verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult)).thenReturn(Collections.emptyList());

        Assertions.assertThrows(Fault.class,
                () -> trustSenderInterceptor.validateVerifiedSenderCertificate(soapMessage, SENDER_PARTY_NAME, false, MESSAGE_ID));
        Assertions.assertNull(soapMessage.get(CertificateExchangeType.getValue()));
    }

    /**
     * Makes WSS4J's results for the message be one verified signature made with the given certificate.
     */
    private WSSecurityEngineResult verifiedSignature(SoapMessage soapMessage, X509Certificate certificate) {
        final WSSecurityEngineResult signatureResult = new WSSecurityEngineResult(WSConstants.SIGN);
        when(verifiedSecurityResultsProvider.getVerifiedSignatureResults(soapMessage)).thenReturn(Collections.singletonList(signatureResult));
        when(verifiedSecurityResultsProvider.getSigningCertificateChain(signatureResult)).thenReturn(Collections.singletonList(certificate));
        return signatureResult;
    }

    private boolean isCertificateValidationScheduled(SoapMessage soapMessage) {
        for (Interceptor<? extends Message> interceptor : soapMessage.getInterceptorChain()) {
            if (interceptor instanceof TrustSenderInterceptor.VerifiedSenderCertificateInterceptor) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void testCheckCertificateValidityEnabled() throws Exception {
        final X509Certificate certificate = pkiUtil.createCertificate(BigInteger.ONE, null);
        final X509Certificate expiredCertificate = pkiUtil.createCertificate(BigInteger.ONE, Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(2).toInstant()), Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(1).toInstant()), null);
        List<Certificate> certificateChain = new ArrayList<>();
        certificateChain.add(certificate);
        List<Certificate> expiredCertificateChain = new ArrayList<>();
        expiredCertificateChain.add(expiredCertificate);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.isCertificateChainValid(certificateChain)).thenReturn(true);
        when(certificateService.isCertificateChainValid(expiredCertificateChain)).thenReturn(false);
        Assertions.assertTrue(trustSenderInterceptor.checkCertificateValidity(certificateChain, "test sender", false));
        Assertions.assertFalse(trustSenderInterceptor.checkCertificateValidity(expiredCertificateChain, "test sender", false));
    }

    @Test
    public void testCheckCertificateValidityDisabled() throws Exception {
        final X509Certificate expiredCertificate = pkiUtil.createCertificate(BigInteger.ONE, Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(2).toInstant()), Date.from(ZonedDateTime.now(ZoneOffset.UTC).minusDays(1).toInstant()), null);
        List<Certificate> expiredCertificateChain = new ArrayList<>();
        expiredCertificateChain.add(expiredCertificate);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(false);
        Assertions.assertTrue(trustSenderInterceptor.checkCertificateValidity(expiredCertificateChain, "test sender", false));
    }

    @Test
    public void testHandleOneTestActivated() throws IOException {
        SoapMessage message = new SoapSampleUtil().createSoapMessage("SOAPMessage2.xml", "id");
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(false);
        trustSenderInterceptor.handleMessage(message);
        // No further verification needed
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionForDynamicSenderParty() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(true);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertEquals(SENDER_CERT_SUBJECT_EXPRESSION, soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should be applied when the sender party was discovered dynamically");
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionForStaticSenderParty() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.isDynamicParty(SENDER_PARTY_NAME)).thenReturn(false);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied when the sender party is statically configured");
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionWithoutExpression() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(null);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied when the expression is not configured");
        verify(pModeProvider, never()).isDynamicParty(anyString());
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionWithDynamicDiscoveryDisabled() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(false);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied when dynamic discovery is disabled for the domain");
        verify(pModeProvider, never()).isDynamicParty(anyString());
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionForSignalMessage() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.SIGNAL_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied to a signal message such as an incoming pull request");
        verify(pModeProvider, never()).isDynamicParty(anyString());
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionForPulledUserMessage() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, null, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied to a user message pulled from another access point, since dynamic discovery is not performed when pulling");
        verify(pModeProvider, never()).isDynamicParty(anyString());
    }
}
