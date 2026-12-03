package eu.domibus.core.ebms3.sender.client;

import eu.domibus.api.crypto.TLSMshCertificateManager;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.certificate.CertificateValidityPeriodFailureFinder;
import eu.domibus.core.crypto.SecurityProfileServiceImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ehcache.IgnoreSizeOfWrapper;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.configuration.jsse.TLSClientParameters;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.transport.http.HTTPConduit;
import org.apache.cxf.transports.http.configuration.HTTPClientPolicy;
import org.apache.neethi.Policy;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.xml.sax.SAXException;

import jakarta.xml.bind.JAXBException;
import javax.xml.parsers.ParserConfigurationException;
import jakarta.xml.soap.SOAPFault;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.Dispatch;
import jakarta.xml.ws.WebServiceException;
import jakarta.xml.ws.soap.SOAPFaultException;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateExpiredException;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Arun Raj
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MSHDispatcherTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MSHDispatcherTest.class);

    private static final String TEST_RESOURCES_DIR = "./src/test/resources";
    private static final String VALID_PMODE_CONFIG_URI = "samplePModes/domibus-configuration-valid.xml";
    private static final String COLON_SEPARATOR = ":";
    private static final String SENDER_BLUE_GW = "blue_gw";
    private static final String RECEIVER_RED_GW = "red_gw";
    private static final String NO_SEC_SERVICE = "noSecService";
    private static final String NO_SEC_ACTION = "noSecAction";
    private static final String LEG_NO_SECNO_SEC_ACTION = "pushNoSecnoSecAction";
    private static final String TEST_SERVICE1 = "testService1";
    private static final String TC1ACTION = "tc1Action";
    private static final String OAE = "OAE";
    private static final String PUSH_TESTCASE1_TC1ACTION = "pushTestcase1tc1Action";

    private static final String ENDPOINT = "http://localhost";

    /** What is recorded for a message whose response is signed with an expired certificate. */
    private static final String EXPIRED_CERTIFICATE_OF_THE_RESPONSE = "The certificate the response is signed with, or a certificate of its chain, "
            + "has expired [NotAfter: Tue Dec 01 16:41:28 UTC 2026]";

    private static final String RESPONSE_SIGNED_WITH_AN_EXPIRED_CERTIFICATE = EXPIRED_CERTIFICATE_OF_THE_RESPONSE
            + ": the response from [" + ENDPOINT + "] cannot be accepted";

    @Mock
    PolicyService policyService;

    @Mock
    TLSMshCertificateManager tlsMshCertificateManager;

    @Mock
    PModeProvider pModeProvider;

    @Mock
    UserMessageRawEnvelopeDao rawEnvelopeLogDao;

    @Mock
    CertificateService certificateService;

    @Mock
    LegConfiguration legConfiguration;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    Configuration configuration;

    @Mock
    jakarta.xml.ws.Service service;

    @Mock
    org.apache.cxf.jaxws.DispatchImpl<SOAPMessage> dispatch;

    @Mock
    HTTPClientPolicy httpClientPolicy;

    @Mock
    Client client;

    @Mock
    HTTPConduit httpConduit;

    @Mock
    TLSClientParameters tlsClientParameters;

    @Mock
    DispatchClientProvider dispatchClientProvider;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    SecurityProfileServiceImpl securityProfileService;

    @Mock
    SecurityProfileProvider securityProfileProvider;

    /** The real collaborator that reads the failures of WSS4J: what it finds decides the error of the dispatch. */
    @Spy
    CertificateValidityPeriodFailureFinder certificateValidityPeriodFailureFinder = new CertificateValidityPeriodFailureFinder();

    @InjectMocks
    MSHDispatcher mshDispatcher;


    /**
     * Happy flow testing with actual data
     *
     * @param requestSoapMessage
     * @throws InvocationTargetException
     * @throws NoSuchMethodException
     * @throws IllegalAccessException
     * @throws JAXBException
     * @throws EbMS3Exception
     * @throws IOException
     * @throws ParserConfigurationException
     * @throws SAXException
     */
    @Test
    public void testDispatch_DoNothingSecurityPolicy_HappyFlow(@Mock final SOAPMessage requestSoapMessage,
            @Mock final Policy policy,
            @Mock final Dispatch<SOAPMessage> dispatch,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException, EbMS3Exception, IOException, ParserConfigurationException, SAXException {
        final String endPoint = "http://localhost";
        final String pModeKey = "myPmodeKey";
        final Domain domain = new Domain("default", "Default");
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
        when(dispatchClientProvider.getClient(domain.getCode(), endPoint, false, securityProfileConfiguration, pModeKey, false))
                .thenReturn(new IgnoreSizeOfWrapper<>(dispatch));

        mshDispatcher.dispatch(requestSoapMessage, endPoint, false, securityProfileConfiguration, legConfiguration, pModeKey);
        verify(dispatch).invoke(requestSoapMessage);

    }

    /**
     * Even if receiver certificate chain validation raises exception, message sending should proceed.
     *
     * @param requestSoapMessage
     * @throws InvocationTargetException
     * @throws NoSuchMethodException
     * @throws IllegalAccessException
     * @throws JAXBException
     * @throws EbMS3Exception
     * @throws IOException
     * @throws ParserConfigurationException
     * @throws SAXException
     */

    @Test
    public void testDispatch_ExceptionDuringDispatch(@Mock final SOAPMessage requestSoapMessage,
            @Mock final Policy policy,
            @Mock final Dispatch<SOAPMessage> dispatch,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException, EbMS3Exception, IOException, ParserConfigurationException, SAXException {
        final String endPoint = "http://localhost";
        final String pModeKey = "myPmodeKey";
        final Domain domain = new Domain("default", "Default");
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
        when(dispatchClientProvider.getClient(domain.getCode(), endPoint, false, securityProfileConfiguration, pModeKey, false))
                .thenReturn(new IgnoreSizeOfWrapper<>(dispatch));
        when(dispatch.invoke(requestSoapMessage)).thenThrow(new WebServiceException());

        try {
            mshDispatcher.dispatch(requestSoapMessage, endPoint, false, securityProfileConfiguration, legConfiguration, pModeKey);
            Assertions.fail("Webservice Exception was expected");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof EbMS3Exception);
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0005, ((EbMS3Exception) e).getEbMS3ErrorCode());
        }

    }

    /**
     * WSS4J reports an expired certificate that is itself in the truststore as a failed check, like an invalid
     * signature. The error recorded for the message names the cause and the date.
     */
    @Test
    void responseSignedWithAnExpiredCertificateThatIsItselfTrustedIsRecordedAsSuch(@Mock final SOAPMessage requestSoapMessage,
                                                                                   @Mock final Dispatch<SOAPMessage> dispatch,
                                                                                   @Mock SOAPFault soapFault,
                                                                                   @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        WSSecurityException expiredCertificate = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK,
                new CertificateExpiredException("NotAfter: Tue Dec 01 16:41:28 UTC 2026"), "invalidCert");

        EbMS3Exception dispatchFailure = dispatchFailingWith(expiredCertificate, requestSoapMessage, dispatch, soapFault, securityProfileConfiguration);

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0101, dispatchFailure.getEbMS3ErrorCode());
        Assertions.assertEquals(RESPONSE_SIGNED_WITH_AN_EXPIRED_CERTIFICATE, dispatchFailure.getErrorDetail());
    }

    /**
     * WSS4J reports an expired certificate that is trusted through its issuer as a failed certificate path. The error
     * recorded for the message is the same as when the certificate itself is trusted.
     */
    @Test
    void responseSignedWithAnExpiredCertificateTrustedThroughItsIssuerIsRecordedAsSuch(@Mock final SOAPMessage requestSoapMessage,
                                                                                       @Mock final Dispatch<SOAPMessage> dispatch,
                                                                                       @Mock SOAPFault soapFault,
                                                                                       @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        CertPathValidatorException certificatePathFailure = new CertPathValidatorException("validity check failed",
                new CertificateExpiredException("NotAfter: Tue Dec 01 16:41:28 UTC 2026"));
        WSSecurityException expiredCertificate = new WSSecurityException(WSSecurityException.ErrorCode.FAILURE,
                certificatePathFailure, "certpath", new Object[]{certificatePathFailure.getMessage()});

        EbMS3Exception dispatchFailure = dispatchFailingWith(expiredCertificate, requestSoapMessage, dispatch, soapFault, securityProfileConfiguration);

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0101, dispatchFailure.getEbMS3ErrorCode());
        Assertions.assertEquals(RESPONSE_SIGNED_WITH_AN_EXPIRED_CERTIFICATE, dispatchFailure.getErrorDetail());
    }

    /**
     * The detail of an error is stored shortened to 255 characters, and the address of an endpoint can be longer than
     * that. The cause and the date come first, so that they are what is kept.
     */
    @Test
    void expiredCertificateIsStillNamedInTheRecordedErrorWhenTheEndpointIsLong(@Mock final SOAPMessage requestSoapMessage,
                                                                               @Mock final Dispatch<SOAPMessage> dispatch,
                                                                               @Mock SOAPFault soapFault,
                                                                               @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        final String longEndpoint = "https://access-point.example.org/" + "a-long-path-segment/".repeat(15) + "domibus/services/msh";
        WSSecurityException expiredCertificate = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK,
                new CertificateExpiredException("NotAfter: Tue Dec 01 16:41:28 UTC 2026"), "invalidCert");

        EbMS3Exception dispatchFailure = dispatchFailingWith(expiredCertificate, longEndpoint, requestSoapMessage, dispatch, soapFault, securityProfileConfiguration);

        Assertions.assertTrue(longEndpoint.length() > 255, "The endpoint of this test must be longer than what is stored of the detail");
        Assertions.assertTrue(dispatchFailure.getErrorDetail().startsWith(EXPIRED_CERTIFICATE_OF_THE_RESPONSE),
                "The recorded detail must still say that the certificate has expired, and when: " + dispatchFailure.getErrorDetail());
    }

    /**
     * A response that WSS4J rejects for another reason keeps the general security error.
     */
    @Test
    void responseRejectedByWss4jForAnotherReasonKeepsTheGeneralSecurityError(@Mock final SOAPMessage requestSoapMessage,
                                                                             @Mock final Dispatch<SOAPMessage> dispatch,
                                                                             @Mock SOAPFault soapFault,
                                                                             @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        WSSecurityException invalidSignature = new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK);

        EbMS3Exception dispatchFailure = dispatchFailingWith(invalidSignature, requestSoapMessage, dispatch, soapFault, securityProfileConfiguration);

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, dispatchFailure.getEbMS3ErrorCode());
        Assertions.assertEquals("Security Error dispatching message to " + ENDPOINT, dispatchFailure.getErrorDetail());
    }

    /**
     * Dispatches a message whose response WSS4J rejects with the given failure, the way the CXF client reports it: a
     * SOAP fault exception caused by a CXF fault that is caused by the failure of WSS4J.
     *
     * @return what the dispatch failed with
     */
    private EbMS3Exception dispatchFailingWith(WSSecurityException wsSecurityException, SOAPMessage requestSoapMessage, Dispatch<SOAPMessage> dispatch,
                                               SOAPFault soapFault, SecurityProfileConfiguration securityProfileConfiguration) {
        return dispatchFailingWith(wsSecurityException, ENDPOINT, requestSoapMessage, dispatch, soapFault, securityProfileConfiguration);
    }

    private EbMS3Exception dispatchFailingWith(WSSecurityException wsSecurityException, String endpoint, SOAPMessage requestSoapMessage, Dispatch<SOAPMessage> dispatch,
                                               SOAPFault soapFault, SecurityProfileConfiguration securityProfileConfiguration) {
        final String pModeKey = "myPmodeKey";
        final Domain domain = new Domain("default", "Default");
        when(domainContextProvider.getCurrentDomain()).thenReturn(domain);
        when(dispatchClientProvider.getClient(domain.getCode(), endpoint, false, securityProfileConfiguration, pModeKey, false))
                .thenReturn(new IgnoreSizeOfWrapper<>(dispatch));
        SOAPFaultException responseRejected = new SOAPFaultException(soapFault);
        responseRejected.initCause(new SoapFault(wsSecurityException.getMessage(), wsSecurityException, null));
        when(dispatch.invoke(requestSoapMessage)).thenThrow(responseRejected);

        return Assertions.assertThrows(EbMS3Exception.class,
                () -> mshDispatcher.dispatch(requestSoapMessage, endpoint, false, securityProfileConfiguration, legConfiguration, pModeKey));
    }

    @Disabled //TODO: to be fixed with EDELIVERY-11863
    @Test
    public void testDispatch_WSSecurityExceptionDuringDispatch(@Mock final SOAPMessage requestSoapMessage,
            @Mock final Policy policy,
            @Mock final Dispatch<SOAPMessage> dispatch,
            @Mock SOAPFault soapFault,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        final String endPoint = "http://localhost";
        final String algorithm = "algorithm";
        final String pModeKey = "myPmodeKey";
        final boolean cacheable = false;
        final Domain domain = new Domain("default", "Default");
        SOAPFaultException exception = new SOAPFaultException(soapFault);
        exception.initCause(new SoapFault("Test", new WSSecurityException(WSSecurityException.ErrorCode.INVALID_SECURITY, "test"), null));
        when(dispatch.invoke(requestSoapMessage)).thenThrow(exception);

        try {
            mshDispatcher.dispatch(requestSoapMessage, endPoint, false, securityProfileConfiguration, legConfiguration, pModeKey);
            Assertions.fail("Webservice Exception was expected");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof EbMS3Exception);
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, ((EbMS3Exception) e).getEbMS3ErrorCode());
        }

    }

    @Disabled //TODO: to be fixed with EDELIVERY-11863
    @Test
    public void testDispatch_SoapFaultDuringDispatch(@Mock final SOAPMessage requestSoapMessage,
            @Mock final Policy policy,
            @Mock final Dispatch<SOAPMessage> dispatch,
            @Mock SOAPFault soapFault,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) {
        final String endPoint = "http://localhost";
        final String algorithm = "algorithm";
        final String pModeKey = "myPmodeKey";
        final boolean cacheable = false;
        final Domain domain = new Domain("default", "Default");
        SOAPFaultException exception = new SOAPFaultException(soapFault);
        exception.initCause(new SoapFault("Test", null));
        when(dispatch.invoke(requestSoapMessage)).thenThrow(exception);

        try {
            mshDispatcher.dispatch(requestSoapMessage, endPoint, false, securityProfileConfiguration, legConfiguration, pModeKey);
            Assertions.fail("Webservice Exception was expected");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof EbMS3Exception);
            Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0005, ((EbMS3Exception) e).getEbMS3ErrorCode());
        }

    }
}

