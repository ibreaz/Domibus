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

