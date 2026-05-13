package eu.domibus.core.security;

import eu.domibus.api.authorization.AuthorizationService;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.certificate.CertificateExchangeType;
import eu.domibus.core.converter.MessageCoreMapper;
import eu.domibus.core.ebms3.EbMS3Exception;
import mockit.*;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import jakarta.xml.soap.SOAPMessage;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JMockitExtension.class)
public class AuthorizationServiceImplTest {

    @Tested
    AuthorizationServiceImpl authorizationServiceImpl;

    @Injectable
    CertificateService certificateService;

    @Injectable
    DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    MessageCoreMapper messageCoreMapper;

    @Injectable
    AuthorizationService authorizationService;

    private final SecurityProfile rsaProfile = new SecurityProfile("rsa", "RSA", 1);

    @Test
    void authorizeUserMessage_authorizationDisabled(@Mocked SOAPMessage request, @Mocked UserMessage userMessage) throws EbMS3Exception {
        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = false;
        }};

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, rsaProfile);

        new FullVerifications() {{
            authorizationService.authorize((List<X509Certificate>) any, (X509Certificate) any, (eu.domibus.api.usermessage.domain.UserMessage) any, (SecurityProfile) any);
            times = 0;
        }};
    }

    @Test
    void authorizeUserMessage_noSecurity(@Mocked SOAPMessage request, @Mocked UserMessage userMessage) throws Exception {
        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = true;

            request.getProperty(CertificateExchangeType.getKey());
            result = CertificateExchangeType.NONE.name();
        }};

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, rsaProfile);

        new FullVerifications() {{
            authorizationService.authorize((List<X509Certificate>) any, (X509Certificate) any, (eu.domibus.api.usermessage.domain.UserMessage) any, (SecurityProfile) any);
            times = 0;
        }};
    }

    @Test
    void authorizeUserMessage_singleCertNoChain(@Mocked SOAPMessage request, @Mocked UserMessage userMessage,
                                                 @Mocked X509Certificate leafCert,
                                                 @Mocked eu.domibus.api.usermessage.domain.UserMessage apiUserMessage) throws Exception {
        String pemChain = "pemCertValue";

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = true;

            request.getProperty(CertificateExchangeType.getKey());
            result = CertificateExchangeType.BINARY_SECURITY_TOKEN.name();

            request.getProperty(CertificateExchangeType.getValue());
            result = pemChain;

            certificateService.deserializeCertificateChainFromPemFormat(pemChain, null);
            List<X509Certificate> singleCertList = new ArrayList<>();
            singleCertList.add(leafCert);
            result = singleCertList;

            certificateService.extractLeafCertificateFromChain((List<X509Certificate>) any);
            result = leafCert;

            messageCoreMapper.userMessageToUserMessageApi(userMessage);
            result = apiUserMessage;
        }};

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, rsaProfile);

        new Verifications() {{
            List<X509Certificate> capturedChain;
            X509Certificate capturedCert;
            authorizationService.authorize(capturedChain = withCapture(), capturedCert = withCapture(), (eu.domibus.api.usermessage.domain.UserMessage) any, (SecurityProfile) any);
            times = 1;
            assertTrue(capturedChain.isEmpty(), "Trust chain should be empty when only a single certificate is present");
            assertSame(leafCert, capturedCert, "The signing certificate should be the leaf certificate");
        }};
    }

    @Test
    void authorizeUserMessage_fullChain(@Mocked SOAPMessage request, @Mocked UserMessage userMessage,
                                         @Mocked X509Certificate leafCert, @Mocked X509Certificate intermediateCert,
                                         @Mocked eu.domibus.api.usermessage.domain.UserMessage apiUserMessage) throws Exception {
        String pemChain = "pemCertChainValue";

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = true;

            request.getProperty(CertificateExchangeType.getKey());
            result = CertificateExchangeType.BINARY_SECURITY_TOKEN.name();

            request.getProperty(CertificateExchangeType.getValue());
            result = pemChain;

            certificateService.deserializeCertificateChainFromPemFormat(pemChain, null);
            List<X509Certificate> certList = new ArrayList<>();
            certList.add(leafCert);
            certList.add(intermediateCert);
            result = certList;

            certificateService.extractLeafCertificateFromChain((List<X509Certificate>) any);
            result = leafCert;

            messageCoreMapper.userMessageToUserMessageApi(userMessage);
            result = apiUserMessage;
        }};

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, rsaProfile);

        new Verifications() {{
            List<X509Certificate> capturedChain;
            X509Certificate capturedCert;
            authorizationService.authorize(capturedChain = withCapture(), capturedCert = withCapture(), (eu.domibus.api.usermessage.domain.UserMessage) any, (SecurityProfile) any);
            times = 1;
            assertEquals(1, capturedChain.size(), "Trust chain should contain the intermediate certificate");
            assertSame(intermediateCert, capturedChain.get(0));
            assertSame(leafCert, capturedCert);
        }};
    }

    @Test
    void authorizeUserMessage_nullLeafCertificate(@Mocked SOAPMessage request, @Mocked UserMessage userMessage,
                                                    @Mocked eu.domibus.api.usermessage.domain.UserMessage apiUserMessage) throws Exception {
        String pemChain = "pemCertValue";

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = true;

            request.getProperty(CertificateExchangeType.getKey());
            result = CertificateExchangeType.KEY_INFO.name();

            request.getProperty(CertificateExchangeType.getValue());
            result = pemChain;

            certificateService.deserializeCertificateChainFromPemFormat(pemChain, null);
            result = Collections.emptyList();

            certificateService.extractLeafCertificateFromChain((List<X509Certificate>) any);
            result = null;

            messageCoreMapper.userMessageToUserMessageApi(userMessage);
            result = apiUserMessage;
        }};

        authorizationServiceImpl.authorizeUserMessage(request, userMessage, rsaProfile);

        new Verifications() {{
            List<X509Certificate> capturedChain;
            X509Certificate capturedCert;
            authorizationService.authorize(capturedChain = withCapture(), capturedCert = withCapture(), (eu.domibus.api.usermessage.domain.UserMessage) any, (SecurityProfile) any);
            times = 1;
            assertTrue(capturedChain.isEmpty(), "Trust chain should be empty when leaf is null");
            assertNull(capturedCert, "Signing certificate should be null when leaf could not be extracted");
        }};
    }

    @Test
    void authorizePullRequest_singleCertNoChain(@Mocked SOAPMessage request,
                                                 @Mocked X509Certificate leafCert) throws Exception {
        String pemChain = "pemCertValue";
        String mpcValue = "http://test.mpc";

        new Expectations() {{
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_ONRECEIVING);
            result = true;

            request.getProperty(CertificateExchangeType.getKey());
            result = CertificateExchangeType.BINARY_SECURITY_TOKEN.name();

            request.getProperty(CertificateExchangeType.getValue());
            result = pemChain;

            certificateService.deserializeCertificateChainFromPemFormat(pemChain, null);
            List<X509Certificate> singleCertList = new ArrayList<>();
            singleCertList.add(leafCert);
            result = singleCertList;

            certificateService.extractLeafCertificateFromChain((List<X509Certificate>) any);
            result = leafCert;
        }};

        authorizationServiceImpl.authorizePullRequest(request, mpcValue, rsaProfile);

        new Verifications() {{
            List<X509Certificate> capturedChain;
            X509Certificate capturedCert;
            authorizationService.authorize(capturedChain = withCapture(), capturedCert = withCapture(), anyString, (SecurityProfile) any);
            times = 1;
            assertTrue(capturedChain.isEmpty(), "Trust chain should be empty when only a single certificate is present");
            assertSame(leafCert, capturedCert);
        }};
    }
}
