package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.model.MessageType;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.receiver.token.BinarySecurityTokenReference;
import eu.domibus.core.ebms3.receiver.token.TokenReferenceExtractor;
import eu.domibus.core.ebms3.sender.interceptor.SoapInterceptorTest;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.test.common.PKIUtil;
import eu.domibus.test.common.SoapSampleUtil;
import org.apache.cxf.binding.soap.SoapMessage;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.bind.JAXBContext;
import javax.xml.soap.SOAPException;
import java.io.IOException;
import java.math.BigInteger;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static eu.domibus.core.ebms3.receiver.interceptor.TrustSenderInterceptor.X_509_V_3;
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
    TokenReferenceExtractor tokenReferenceExtractor;

    @Mock
    Wss4JMultiDomainCryptoProvider wss4JMultiDomainCryptoProvider;

    @Mock
    PModeProvider pModeProvider;

    @InjectMocks
    TrustSenderInterceptor trustSenderInterceptor;

    PKIUtil pkiUtil = new PKIUtil();

    private static final String SENDER_CERT_SUBJECT_EXPRESSION = ".*";

    private static final String SENDER_PARTY_NAME = "domibus-blue";

    @Test
    public void testHandleMessageBinaryToken() throws Exception {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        Element securityHeader = mock(Element.class);
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        when(tokenReferenceExtractor.extractTokenReference(any())).thenReturn(binarySecurityTokenReference);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-99bde7b7-932f-4dbd-82dd-3539ba51791b");
        when(binarySecurityTokenReference.getValueType()).thenReturn("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#" + X_509_V_3);
        when(certificateService.extractLeafCertificateFromChain(anyList())).thenReturn(x509Certificate);
        testHandleMessage(doc);
    }

    @Test
    void testSenderTrustFault() throws Exception {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        Element securityHeader = mock(Element.class);
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        when(tokenReferenceExtractor.extractTokenReference(any())).thenReturn(binarySecurityTokenReference);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-99bde7b7-932f-4dbd-82dd-3539ba51791b");
        when(binarySecurityTokenReference.getValueType()).thenReturn("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#" + X_509_V_3);
        when(certificateService.isCertificateChainValid(anyList())).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.extractLeafCertificateFromChain(anyList())).thenReturn(x509Certificate);
        Assertions.assertThrows(org.apache.cxf.interceptor.Fault.class, () -> testHandleMessage(doc));
    }

    @Test
    public void testSenderTrustNoSenderVerification() throws Exception {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        Element securityHeader = mock(Element.class);
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        when(tokenReferenceExtractor.extractTokenReference(any())).thenReturn(binarySecurityTokenReference);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-99bde7b7-932f-4dbd-82dd-3539ba51791b");
        when(binarySecurityTokenReference.getValueType()).thenReturn("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#" + X_509_V_3);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(false);
        when(certificateService.extractLeafCertificateFromChain(anyList())).thenReturn(x509Certificate);
        testHandleMessage(doc);
        verify(certificateService, never()).isCertificateChainValid(anyList());
    }

    @Test
    public void testGetCertificateFromBinarySecurityTokenX509v3() throws Exception {
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-9973d6a2-7819-4de2-a3d2-1bbdb2506df8");
        when(binarySecurityTokenReference.getValueType()).thenReturn("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#" + X_509_V_3);
        Document doc = readDocument("dataset/as4/RawXMLMessageWithSpaces.xml");
        final List<? extends Certificate> xc = trustSenderInterceptor.getCertificateFromBinarySecurityToken(doc.getDocumentElement(), binarySecurityTokenReference);
        Assertions.assertNotNull(xc.get(0));
        Assertions.assertNotNull(((X509Certificate) xc.get(0)).getIssuerDN());
    }

    @Test
    public void testGetCertificateFromBinarySecurityTokenX509PKIPathv1() throws Exception {
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-9973d6a2-7819-4de2-a3d2-1bbdb2506df8");
        when(binarySecurityTokenReference.getValueType()).thenReturn("http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#X509PKIPathv1");
        Document doc = readDocument("dataset/as4/RawXMLMessageWithSpacesAndPkiPath.xml");
        final List<? extends Certificate> certificateFromBinarySecurityToken = trustSenderInterceptor.getCertificateFromBinarySecurityToken(doc.getDocumentElement(), binarySecurityTokenReference);
        Assertions.assertNotNull(certificateFromBinarySecurityToken.get(0));
        Assertions.assertNotNull(((X509Certificate) certificateFromBinarySecurityToken.get(0)).getIssuerDN());
    }


    protected void testHandleMessage(Document doc) throws SOAPException {
        SoapMessage soapMessage = getSoapMessageForDom(doc);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING)).thenReturn(true);
        trustSenderInterceptor.handleMessage(soapMessage);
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
        when(pModeProvider.getPartyByName(SENDER_PARTY_NAME)).thenReturn(buildParty(true));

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
        when(pModeProvider.getPartyByName(SENDER_PARTY_NAME)).thenReturn(buildParty(false));

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied when the sender party is statically configured");
    }

    @Test
    public void testSetDynamicReceiverCertSubjectExpressionForUnknownSenderParty() throws Exception {
        //GIVEN
        SoapMessage soapMessage = getSoapMessageForDom(readDocument("dataset/as4/SoapRequestBinaryToken.xml"));
        when(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_DYNAMIC_RECEIVER_VALIDATION_EXPRESSION)).thenReturn(SENDER_CERT_SUBJECT_EXPRESSION);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY)).thenReturn(true);
        when(pModeProvider.getPartyByName(SENDER_PARTY_NAME)).thenReturn(null);

        //WHEN
        trustSenderInterceptor.setDynamicReceiverCertSubjectExpression(soapMessage, MessageType.USER_MESSAGE, SENDER_PARTY_NAME);

        //THEN
        Assertions.assertNull(soapMessage.get(SIG_SUBJECT_CERT_CONSTRAINTS),
                "The certificate subject constraint should not be applied when the sender party is not present in the PMode");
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
        verify(pModeProvider, never()).getPartyByName(anyString());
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
        verify(pModeProvider, never()).getPartyByName(anyString());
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
        verify(pModeProvider, never()).getPartyByName(anyString());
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
        verify(pModeProvider, never()).getPartyByName(anyString());
    }

    private Party buildParty(boolean dynamic) {
        Party party = new Party();
        party.setName(SENDER_PARTY_NAME);
        party.setDynamic(dynamic);
        return party;
    }
}
