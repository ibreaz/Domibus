package eu.domibus.core.crypto;

import com.google.common.collect.Lists;
import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.crypto.spi.DomainCryptoServiceSpi;
import eu.domibus.core.crypto.spi.DomainSpi;
import eu.domibus.core.crypto.spi.model.TrustContext;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.message.mapper.Ebms3MessagingUserMessageDtoMapper;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.security.cert.X509Certificate;
import java.util.Collections;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_EXTENSION_IAM_TRUST_ENABLED;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI;
import static eu.domibus.messaging.MessageConstants.EMBS3_MESSAGING_OBJECT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomainCryptoServiceImplTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private eu.domibus.api.multitenancy.Domain domain;

    @Mock
    private CertificateService certificateService;

    @Mock
    private KeystorePersistenceService keystorePersistenceService;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private Ebms3MessagingUserMessageDtoMapper ebms3MessagingUserMessageDtoMapper;

    @InjectMocks
    private DomainCryptoServiceImpl domainCryptoService;

    @BeforeEach
    public void setup() {
        
    }

    @Test
    public void init() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }


    @Test
    void initTooManyProviderForGivenIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn(dss);
        when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    void initNoProviderCorrespondToIdentifier() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        lenient().when(defaultSpi.getIdentifier()).thenReturn(dss);
        lenient().when(dssSpi.getIdentifier()).thenReturn(dss);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList());
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        Assertions.assertThrows(IllegalStateException.class, () -> domainCryptoService.init());
    }

    @Test
    public void initTrustStore() {
        final String dss = "DSS";
        final DomainCryptoServiceSpi defaultSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        final DomainCryptoServiceSpi dssSpi = Mockito.mock(DomainCryptoServiceSpi.class);
        when(defaultSpi.getIdentifier()).thenReturn("DEFAULT");
        when(dssSpi.getIdentifier()).thenReturn(dss);
        when(domain.getCode()).thenReturn("DEF");
        when(domain.getName()).thenReturn("DEFAULT");
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(defaultSpi, dssSpi));
        when(domainCryptoService.getIamAuthenticationIdentifier()).thenReturn(dss);

        domainCryptoService.init();

        verify(dssSpi).setDomain(new DomainSpi("DEF", "DEFAULT"));
        verify(dssSpi).init();
    }

    @Test
    void addCertificateToKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.addCertificateToKeyStore(certificate, "red_gw_cert", true));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).addCertificateToKeyStore(any(), any(), anyBoolean());
    }

    @Test
    void removeCertificateFromKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.removeCertificateFromKeyStore("red_gw_cert"));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).removeCertificateFromKeyStore(any());
    }

    @Test
    void replaceKeyStore_readOnlyKeyStore_rejectedBeforeReachingTheStore() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(true);
        KeyStoreContentInfo storeInfo = Mockito.mock(KeyStoreContentInfo.class);

        CryptoException exception = Assertions.assertThrows(CryptoException.class,
                () -> domainCryptoService.replaceKeyStore(storeInfo));

        Assertions.assertTrue(exception.getMessage().contains("read-only"), exception.getMessage());
        verify(iamProvider, never()).replaceKeyStoreAndGetIssues(any());
    }

    @Test
    void addAndRemoveCertificate_writableKeyStore_delegatedToTheIamProvider() {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        X509Certificate certificate = Mockito.mock(X509Certificate.class);
        when(iamProvider.addCertificateToKeyStore(certificate, "green_gw", true)).thenReturn(true);
        when(iamProvider.removeCertificateFromKeyStore("green_gw")).thenReturn(true);

        Assertions.assertTrue(domainCryptoService.addCertificateToKeyStore(certificate, "green_gw", true));
        Assertions.assertTrue(domainCryptoService.removeCertificateFromKeyStore("green_gw"));
    }

    private DomainCryptoServiceSpi initWithKeyStoreReadOnly(boolean readOnly) {
        final DomainCryptoServiceSpi iamProvider = Mockito.mock(DomainCryptoServiceSpi.class);
        when(iamProvider.getIdentifier()).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        when(domibusPropertyProvider.getProperty(domain, DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER)).thenReturn(DEFAULT_AUTHENTICATION_SPI);
        domainCryptoService.setDomainCryptoServiceSpiList(Lists.newArrayList(iamProvider));
        domainCryptoService.init();

        KeystorePersistenceInfo keyStorePersistenceInfo = Mockito.mock(KeystorePersistenceInfo.class);
        lenient().when(keyStorePersistenceInfo.isReadOnly()).thenReturn(readOnly);
        lenient().when(keyStorePersistenceInfo.getName()).thenReturn("domibus.keystore");
        lenient().when(keystorePersistenceService.getKeyStorePersistenceInfo()).thenReturn(keyStorePersistenceInfo);
        return iamProvider;
    }

    @Test
    void verifyTrust_trustValidationDisabled() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(false);

        X509Certificate[] certs = new X509Certificate[]{Mockito.mock(X509Certificate.class)};
        domainCryptoService.verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList());

        verify(iamProvider, never()).verifyTrust(any(X509Certificate[].class), anyBoolean(), any(), any());
        verify(iamProvider, never()).verifyTrust(any(X509Certificate[].class), anyBoolean(), any(), any(), any(), any());
        verify(iamProvider, never()).verifyTrust(any(TrustContext.class));
    }

    @Test
    void verifyTrust_trustValidationEnabled_withoutExchange() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(true);

        try (MockedStatic<PhaseInterceptorChain> mockedChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            mockedChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(null);

            X509Certificate[] certs = new X509Certificate[]{Mockito.mock(X509Certificate.class)};
            domainCryptoService.verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList());

            verify(iamProvider).verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList());
            verify(iamProvider).verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList(), null, null);

            ArgumentCaptor<TrustContext> captor = ArgumentCaptor.forClass(TrustContext.class);
            verify(iamProvider).verifyTrust(captor.capture());
            TrustContext trustContext = captor.getValue();
            Assertions.assertNotNull(trustContext);
            Assertions.assertNotNull(trustContext.getTrustVerificationData());
            Assertions.assertSame(certs, trustContext.getTrustVerificationData().getCerts());
            Assertions.assertTrue(trustContext.getTrustVerificationData().isEnableRevocation());
            Assertions.assertNotNull(trustContext.getUserMessageContext());
            Assertions.assertNull(trustContext.getUserMessageContext().getUserMessageDTO());
            Assertions.assertNull(trustContext.getUserMessageContext().getUserMessagePmodeData());
        }
    }

    @Test
    void verifyTrust_trustValidationEnabled_withExchangeAndPmodeData() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(true);

        Message soapMessage = Mockito.mock(Message.class);
        Exchange exchange = Mockito.mock(Exchange.class);
        when(soapMessage.getExchange()).thenReturn(exchange);

        Ebms3Messaging ebms3Messaging = Mockito.mock(Ebms3Messaging.class);
        when(exchange.get(EMBS3_MESSAGING_OBJECT)).thenReturn(ebms3Messaging);

        UserMessageDTO userMessageDTO = Mockito.mock(UserMessageDTO.class);
        when(ebms3MessagingUserMessageDtoMapper.convertFromEbms3MessagingToUserMessageDto(ebms3Messaging)).thenReturn(userMessageDTO);

        SecurityProfileConfiguration secConfig = Mockito.mock(SecurityProfileConfiguration.class);
        SecurityProfile securityProfile = new SecurityProfile("rsa", "RSA", 1);
        when(secConfig.getSecurityProfile()).thenReturn(securityProfile);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(secConfig);

        SecurityProfileDTO securityProfileDTO = Mockito.mock(SecurityProfileDTO.class);
        when(coreMapper.securityProfileApiToDTO(securityProfile)).thenReturn(securityProfileDTO);

        UserMessagePmodeData expectedPmodeData = new UserMessagePmodeData("testService", "testAction", "blue_gw");
        when(exchange.get(PModeConstants.USER_MESSAGE_PMODE_DATA)).thenReturn(expectedPmodeData);

        try (MockedStatic<PhaseInterceptorChain> mockedChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            mockedChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapMessage);

            X509Certificate[] certs = new X509Certificate[]{Mockito.mock(X509Certificate.class)};
            domainCryptoService.verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList());

            verify(iamProvider).verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList());
            verify(iamProvider).verifyTrust(certs, true, Collections.emptyList(), Collections.emptyList(), userMessageDTO, securityProfileDTO);

            ArgumentCaptor<TrustContext> captor = ArgumentCaptor.forClass(TrustContext.class);
            verify(iamProvider).verifyTrust(captor.capture());
            TrustContext trustContext = captor.getValue();
            Assertions.assertNotNull(trustContext);
            Assertions.assertSame(expectedPmodeData, trustContext.getUserMessageContext().getUserMessagePmodeData());
            Assertions.assertSame(userMessageDTO, trustContext.getUserMessageContext().getUserMessageDTO());
            Assertions.assertSame(securityProfileDTO, trustContext.getUserMessageContext().getSecurityProfileDTO());
        }
    }

    @Test
    void verifyTrust_trustValidationEnabled_withExchangeFallbackFromPmodeKey() throws WSSecurityException {
        final DomainCryptoServiceSpi iamProvider = initWithKeyStoreReadOnly(false);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED)).thenReturn(true);

        Message soapMessage = Mockito.mock(Message.class);
        Exchange exchange = Mockito.mock(Exchange.class);
        when(soapMessage.getExchange()).thenReturn(exchange);

        when(exchange.get(EMBS3_MESSAGING_OBJECT)).thenReturn(null);
        when(exchange.get(PModeConstants.SECURITY_PROFILE_CONFIGURATION)).thenReturn(null);
        when(exchange.get(PModeConstants.USER_MESSAGE_PMODE_DATA)).thenReturn(null);
        String pModeKey = "blue_gw" + PModeConstants.PMODEKEY_SEPARATOR + "red_gw" + PModeConstants.PMODEKEY_SEPARATOR + "testService" + PModeConstants.PMODEKEY_SEPARATOR + "testAction" + PModeConstants.PMODEKEY_SEPARATOR + "agreement" + PModeConstants.PMODEKEY_SEPARATOR + "pushTest";
        when(exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);

        try (MockedStatic<PhaseInterceptorChain> mockedChain = Mockito.mockStatic(PhaseInterceptorChain.class)) {
            mockedChain.when(PhaseInterceptorChain::getCurrentMessage).thenReturn(soapMessage);

            X509Certificate[] certs = new X509Certificate[]{Mockito.mock(X509Certificate.class)};
            domainCryptoService.verifyTrust(certs, false, Collections.emptyList(), Collections.emptyList());

            ArgumentCaptor<TrustContext> captor = ArgumentCaptor.forClass(TrustContext.class);
            verify(iamProvider).verifyTrust(captor.capture());
            TrustContext trustContext = captor.getValue();
            Assertions.assertNotNull(trustContext);
            UserMessagePmodeData resolvedPmodeData = trustContext.getUserMessageContext().getUserMessagePmodeData();
            Assertions.assertNotNull(resolvedPmodeData);
            Assertions.assertEquals("blue_gw", resolvedPmodeData.getPartyName());
            Assertions.assertEquals("testService", resolvedPmodeData.getServiceName());
            Assertions.assertEquals("testAction", resolvedPmodeData.getActionName());
        }
    }
}

