package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.receiver.token.BinarySecurityTokenReference;
import eu.domibus.core.ebms3.receiver.token.TokenReferenceExtractor;
import eu.domibus.core.ebms3.sender.interceptor.SoapInterceptorTest;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import eu.domibus.test.common.SoapSampleUtil;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.core.ebms3.receiver.interceptor.TrustSenderInterceptor.X_509_V_3;
import static org.mockito.Mockito.*;

import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import jakarta.xml.bind.JAXBContext;
import javax.xml.parsers.ParserConfigurationException;
import jakarta.xml.soap.SOAPException;
import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.security.NoSuchProviderException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;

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

    @InjectMocks
    TrustSenderInterceptor trustSenderInterceptor;

    PKIUtil pkiUtil = new PKIUtil();

    @Test
    @Disabled("EDELIVERY-16641")
    public void testHandleMessageBinaryToken() throws Exception {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        Element securityHeader = mock(Element.class);
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        when(tokenReferenceExtractor.extractTokenReference(any())).thenReturn(binarySecurityTokenReference);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-99bde7b7-932f-4dbd-82dd-3539ba51791b");
        when(binarySecurityTokenReference.getValueType()).thenReturn(X_509_V_3);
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
        when(binarySecurityTokenReference.getValueType()).thenReturn(X_509_V_3);
        when(certificateService.isCertificateChainValid(anyList())).thenReturn(false);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(true);
        when(certificateService.extractLeafCertificateFromChain(anyList())).thenReturn(x509Certificate);
        Assertions.assertThrows(org.apache.cxf.interceptor.Fault.class, () -> testHandleMessage(doc));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testSenderTrustNoSenderVerification() throws Exception {
        Document doc = readDocument("dataset/as4/SoapRequestBinaryToken.xml");
        Element securityHeader = mock(Element.class);
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        when(tokenReferenceExtractor.extractTokenReference(any())).thenReturn(binarySecurityTokenReference);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-99bde7b7-932f-4dbd-82dd-3539ba51791b");
        when(binarySecurityTokenReference.getValueType()).thenReturn(X_509_V_3);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONRECEIVING)).thenReturn(false);
        when(certificateService.extractLeafCertificateFromChain(anyList())).thenReturn(x509Certificate);
        testHandleMessage(doc);
        verify(certificateService, never()).isCertificateChainValid(anyList());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetCertificateFromBinarySecurityTokenX509v3() throws Exception {
        BinarySecurityTokenReference binarySecurityTokenReference = mock(BinarySecurityTokenReference.class);
        when(binarySecurityTokenReference.getUri()).thenReturn("#X509-9973d6a2-7819-4de2-a3d2-1bbdb2506df8");
        when(binarySecurityTokenReference.getValueType()).thenReturn(X_509_V_3);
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
}
