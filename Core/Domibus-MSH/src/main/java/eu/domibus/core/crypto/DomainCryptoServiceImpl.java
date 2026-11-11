package eu.domibus.core.crypto;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pki.*;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.crypto.api.DomainCryptoService;
import eu.domibus.core.crypto.spi.*;
import eu.domibus.core.crypto.spi.model.*;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.security.AuthorizationExceptionConverter;
import eu.domibus.ext.domain.PartyIdDTO;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.ext.domain.ValidationIssueDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.CryptoType;
import org.apache.wss4j.common.ext.WSSecurityException;

import javax.security.auth.callback.CallbackHandler;
import jakarta.xml.ws.WebServiceException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static eu.domibus.api.pmode.PModeConstants.*;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.DEFAULT_AUTHENTICATION_SPI;

/**
 * @author Cosmin Baciu
 * @since 4.0
 */
public class DomainCryptoServiceImpl implements DomainCryptoService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomainCryptoServiceImpl.class);


    private DomainCryptoServiceSpi iamProvider;

    private Domain domain;

    protected List<DomainCryptoServiceSpi> domainCryptoServiceSpiList;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    protected final CertificateService certificateService;

    private final KeystorePersistenceService keystorePersistenceService;

    protected final DomibusCoreMapper coreMapper;

    protected TrustContextUserMessageResolver trustContextUserMessageResolver;

    public DomainCryptoServiceImpl(Domain domain,
                                   List<DomainCryptoServiceSpi> domainCryptoServiceSpiList,
                                   DomibusPropertyProvider domibusPropertyProvider,
                                   CertificateService certificateService,
                                   KeystorePersistenceService keystorePersistenceService,
                                   DomibusCoreMapper coreMapper,
                                   TrustContextUserMessageResolver trustContextUserMessageResolver) {
        this.domain = domain;
        this.domainCryptoServiceSpiList = domainCryptoServiceSpiList;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.certificateService = certificateService;
        this.keystorePersistenceService = keystorePersistenceService;
        this.coreMapper = coreMapper;
        this.trustContextUserMessageResolver = trustContextUserMessageResolver;
    }

    public void init() {
        getIAMProvider();
        iamProvider.init();
    }

    @Override
    public X509Certificate getCertificateFromKeyStore(String alias) throws KeyStoreException {
        return iamProvider.getCertificateFromKeyStore(alias);
    }

    @Override
    public X509Certificate getCertificateFromTrustStore(String alias) throws KeyStoreException {
        return iamProvider.getCertificateFromTrustStore(alias);
    }

    @Override
    public X509Certificate[] getX509Certificates(CryptoType cryptoType) throws WSSecurityException {
        return iamProvider.getX509Certificates(cryptoType);
    }

    @Override
    public String getX509Identifier(X509Certificate cert) throws WSSecurityException {
        return iamProvider.getX509Identifier(cert);
    }

    @Override
    public PrivateKey getPrivateKey(X509Certificate certificate, CallbackHandler callbackHandler) {
        try {
            return iamProvider.getPrivateKey(certificate, callbackHandler);
        } catch (WSSecurityException e) {
            try {
                LOG.info("Error when trying to retrieve the private key for certificate [{}]", certificate, e);
                String identifier = iamProvider.getX509Identifier(certificate);
                throw new DomibusCertificateException("Could not retrieve private key for alias: " + identifier, e);
            } catch (WSSecurityException ex) {
                throw new DomibusCertificateException("Could not retrieve X509 identifier for certificate: " + certificate, ex);
            }
        }
    }

    @Override
    public PrivateKey getPrivateKey(PublicKey publicKey, CallbackHandler callbackHandler) throws WSSecurityException {
        return iamProvider.getPrivateKey(publicKey, callbackHandler);
    }

    @Override
    public PrivateKey getPrivateKey(String identifier, String password) throws WSSecurityException {
        return iamProvider.getPrivateKey(identifier, password);
    }

    @Override
    public void verifyTrust(PublicKey publicKey) throws WSSecurityException {
        if (!isTrustValidationEnabled()) {
            LOG.debug("Trust verification is disabled, publicKey will not be validated at this stage");
            return;
        }
        iamProvider.verifyTrust(publicKey);
    }

    @Override
    public void verifyTrust(X509Certificate[] certs, boolean enableRevocation, Collection<Pattern> subjectCertConstraints, Collection<Pattern> issuerCertConstraints) throws WSSecurityException {
        if (!isTrustValidationEnabled()) {
            LOG.debug("Trust verification is disabled, certificates will not be validated at this stage");
            return;
        }
        Message receivedMessage = PhaseInterceptorChain.getCurrentMessage();
        UserMessageDTO userMessageDTO = trustContextUserMessageResolver.getReceivedUserMessage(receivedMessage);

        SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) receivedMessage.getExchange().get(SECURITY_PROFILE_CONFIGURATION);

        SecurityProfileDTO securityProfileDTO = null;
        if (securityProfileConfiguration != null) {
            final SecurityProfile securityProfile = securityProfileConfiguration.getSecurityProfile();
            securityProfileDTO = coreMapper.securityProfileApiToDTO(securityProfile);
        }

        try {
            //we need to call all methods below because we don't know which one is implemented by the custom implementation

            //we call the method which existed initially
            LOG.debug("Verifying trust");
            iamProvider.verifyTrust(certs, enableRevocation, subjectCertConstraints, issuerCertConstraints);

            //we need to call this method which was added later with an extra UserMessageDTO and SecurityProfileDTO parameters
            LOG.debug("Verifying trust using an extra parameters UserMessageDTO and SecurityProfileDTO");
            iamProvider.verifyTrust(certs, enableRevocation, subjectCertConstraints, issuerCertConstraints, userMessageDTO, securityProfileDTO);

            //we need to call this method which was added with TrustContext parameter, but only when a UserMessage is known for the received message, see DomainCryptoServiceSpi#verifyTrust(TrustContext)
            TrustVerificationData trustVerificationData = new TrustVerificationData(certs, enableRevocation, subjectCertConstraints, issuerCertConstraints);
            TrustContext trustContext = createTrustContext(receivedMessage, userMessageDTO, securityProfileDTO, trustVerificationData);
            if (trustContext == null) {
                LOG.debug("No UserMessage known for the received message, skipping the trust verification using TrustContext parameter");
                return;
            }
            LOG.debug("Verifying trust using TrustContext parameter");
            iamProvider.verifyTrust(trustContext);
        } catch (AuthenticationException e) {
            if (e.getCause() != null) {
                throw e;
            }
            LOG.error("Certificate validation error", e);
            AuthenticationError authenticationError = e.getAuthenticationError();
            switch (authenticationError) {
                case EBMS_0101:
                    throw new WebServiceException(EbMS3ExceptionBuilder.getInstance()
                            .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0101)
                            .message("Sender certificate is not valid or has been revoked")
                            .refToMessageId(LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID))
                            .cause(e)
                            .mshRole(MSHRole.RECEIVING)
                            .build());
                default:
                    throw new WebServiceException(EbMS3ExceptionBuilder.getInstance()
                            .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                            .message("unknown error occurred")
                            .refToMessageId(LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID))
                            .cause(e)
                            .build());
            }
        } catch (AuthorizationException e) {
            EbMS3Exception ebMS3Exception = AuthorizationExceptionConverter.toEbMS3Exception(e);
            if (StringUtils.isBlank(ebMS3Exception.getRefToMessageId())) {
                // the authorization module did not say which message it refused: use the message being received
                ebMS3Exception.setRefToMessageId(LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID));
            }
            ebMS3Exception.setMshRole(MSHRole.RECEIVING);
            throw new WebServiceException(ebMS3Exception);
        }
    }

    /**
     * Creates the TrustContext for a received UserMessage, or for a received receipt or error with the UserMessage it
     * answers; returns null when no UserMessage is known for the received message.
     */
    protected TrustContext createTrustContext(Message receivedMessage, UserMessageDTO receivedUserMessage,
                                              SecurityProfileDTO securityProfileDTO, TrustVerificationData trustVerificationData) {
        if (receivedUserMessage != null) {
            PartyIdDTO signerPartyId = trustContextUserMessageResolver.getSignerOfReceivedUserMessage(receivedUserMessage);
            LOG.debug("Received UserMessage [{}], expected to be signed by its From party [{}]", getMessageId(receivedUserMessage), signerPartyId);
            return newTrustContext(receivedMessage, trustVerificationData, receivedUserMessage, securityProfileDTO, signerPartyId);
        }
        UserMessageDTO answeredUserMessage = trustContextUserMessageResolver.getAnsweredUserMessage(receivedMessage);
        if (answeredUserMessage != null) {
            PartyIdDTO signerPartyId = trustContextUserMessageResolver.getSignerOfSignalAnswering(answeredUserMessage);
            LOG.debug("Received receipt or error answering UserMessage [{}], expected to be signed by the To party [{}] of that UserMessage", getMessageId(answeredUserMessage), signerPartyId);
            return newTrustContext(receivedMessage, trustVerificationData, answeredUserMessage, securityProfileDTO, signerPartyId);
        }
        return null;
    }

    private static String getMessageId(UserMessageDTO userMessageDTO) {
        return userMessageDTO.getMessageInfo() == null ? null : userMessageDTO.getMessageInfo().getMessageId();
    }

    private TrustContext newTrustContext(Message receivedMessage, TrustVerificationData trustVerificationData, UserMessageDTO userMessageDTO,
                                         SecurityProfileDTO securityProfileDTO, PartyIdDTO signerPartyId) {
        UserMessagePmodeData userMessagePmodeData = trustContextUserMessageResolver.getUserMessagePmodeData(receivedMessage.getExchange());
        UserMessageContext userMessageContext = new UserMessageContext(userMessageDTO, securityProfileDTO, userMessagePmodeData);
        return new TrustContext(trustVerificationData, userMessageContext, signerPartyId);
    }

    @Override
    public String getDefaultX509Identifier() throws WSSecurityException {
        return iamProvider.getDefaultX509Identifier();
    }

    @Override
    public String getPrivateKeyPassword(String alias) {
        return iamProvider.getPrivateKeyPassword(alias);
    }

    @Override
    public List<ValidationIssue> replaceTrustStore(eu.domibus.api.pki.KeyStoreContentInfo storeInfo) {
        try {
            KeyStoreContentInfoDTO keyStoreContentInfoDTO = coreMapper.keyStoreContentInfoToKeyStoreContentInfoDTO(storeInfo);
            iamProvider.replaceTrustStore(keyStoreContentInfoDTO);
            return List.of();
        } catch (SameResourceCryptoSpiException ex) {
            throw new SameResourceCryptoException(ex.getName(), ex.getLocation(), ex.getMessage());
        } catch (CryptoSpiException ex) {
            throw new CryptoException(ex);
        }
    }

    @Override
    public List<ValidationIssue> replaceKeyStore(KeyStoreContentInfo storeInfo) {
        checkKeyStoreIsWritable("replaced");
        if (storeInfo.isReadOnly()) {
            LOG.warn("Will skip replacing the KeyStore because it is read-only");
            return List.of();
        }
        try {
            KeyStoreContentInfoDTO keyStoreContentInfoDTO = coreMapper.keyStoreContentInfoToKeyStoreContentInfoDTO(storeInfo);
            List<ValidationIssueDTO> issues = iamProvider.replaceKeyStoreAndGetIssues(keyStoreContentInfoDTO);
            return coreMapper.validationIssueDtoListToValidationIssueList(issues);
        } catch (SameResourceCryptoSpiException ex) {
            throw new SameResourceCryptoException(ex.getName(), ex.getLocation(), ex.getMessage());
        } catch (CryptoSpiException ex) {
            throw new CryptoException(ex);
        }
    }

    @Override
    public KeyStore getKeyStore() {
        return iamProvider.getKeyStore();
    }

    @Override
    public KeyStore getTrustStore() {
        return iamProvider.getTrustStore();
    }

    @Override
    public Crypto getCrypto() {
        return iamProvider.getCrypto();
    }

    @Override
    public boolean isCertificateChainValid(String alias) throws DomibusCertificateException {
        return iamProvider.isCertificateChainValid(alias);
    }

    @Override
    public boolean addCertificateToTrustStore(X509Certificate certificate, String alias, boolean overwrite) {
        return iamProvider.addCertificateToTrustStore(certificate, alias, overwrite);
    }

    @Override
    public void addCertificatesToTrustStore(List<CertificateEntry> certificates, boolean overwrite) {
        List<CertificateEntrySpi> list = certificates.stream()
                .map(c -> new CertificateEntrySpi(c.getAlias(), c.getCertificate()))
                .collect(Collectors.toList());
        iamProvider.addCertificatesToTrustStore(list, overwrite);
    }

    @Override
    public List<StoreEntry> getKeyStoreEntries() {
        KeyStore store = iamProvider.getKeyStore();
        return certificateService.getStoreEntries(store);
    }

    @Override
    public KeyStoreContentInfo getKeyStoreContent() {
        KeyStore store = iamProvider.getKeyStore();
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getKeyStorePersistenceInfo();
        return certificateService.getStoreContent(store, persistenceInfo.getName(), persistenceInfo.getPassword());
    }

    @Override
    public KeystorePersistenceInfo getKeyStorePersistenceInfo() {
        return keystorePersistenceService.getKeyStorePersistenceInfo();
    }

    @Override
    public List<StoreEntry> getTrustStoreEntries() {
        KeyStore store = iamProvider.getTrustStore();
        return certificateService.getStoreEntries(store);
    }

    @Override
    public KeyStoreContentInfo getTrustStoreContent() {
        KeyStore store = iamProvider.getTrustStore();
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
        return certificateService.getStoreContent(store, persistenceInfo.getName(), persistenceInfo.getPassword());
    }

    @Override
    public KeystorePersistenceInfo getTrustStorePersistenceInfo() {
        return keystorePersistenceService.getTrustStorePersistenceInfo();
    }

    @Override
    public boolean removeCertificateFromTrustStore(String alias) {
        return iamProvider.removeCertificateFromTrustStore(alias);
    }

    @Override
    public void removeCertificatesFromTrustStore(List<String> aliases) {
        iamProvider.removeCertificatesFromTrustStore(aliases);
    }

    @Override
    public boolean addEntriesToKeyStore(KeyStore source, String password, String... aliases) {
        checkKeyStoreIsWritable("added to it");
        return iamProvider.addKeyEntriesToKeystore(source, password, aliases);
    }

    @Override
    public boolean removeEntriesFromKeyStore(String... aliases) {
        checkKeyStoreIsWritable("removed from it");
        return iamProvider.removeKeyEntriesFromKeystore(aliases);
    }

    @Override
    public boolean addCertificateToKeyStore(X509Certificate certificate, String alias, boolean overwrite) {
        checkKeyStoreIsWritable("added to it");
        return iamProvider.addCertificateToKeyStore(certificate, alias, overwrite);
    }

    @Override
    public boolean removeCertificateFromKeyStore(String alias) {
        checkKeyStoreIsWritable("removed from it");
        return iamProvider.removeCertificateFromKeyStore(alias);
    }

    protected void checkKeyStoreIsWritable(String operation) {
        KeystorePersistenceInfo persistenceInfo = keystorePersistenceService.getKeyStorePersistenceInfo();
        if (persistenceInfo.isReadOnly()) {
            String message = String.format("The keystore [%s] of domain [%s] is read-only (e.g. kept in an HSM): certificates and keys cannot be %s.",
                    persistenceInfo.getName(), domain.getCode(), operation);
            LOG.warn(message);
            throw new CryptoException(message);
        }
    }

    protected void setDomainCryptoServiceSpiList(List<DomainCryptoServiceSpi> domainCryptoServiceSpiList) {
        this.domainCryptoServiceSpiList = domainCryptoServiceSpiList;
    }

    @Override
    public void resetKeyStore() {
        getIAMProvider();
        iamProvider.resetKeyStore();
    }

    @Override
    public void resetTrustStore() {
        getIAMProvider();
        iamProvider.resetTrustStore();
    }

    @Override
    public void resetStores() {
        getIAMProvider();
        iamProvider.resetKeyStore();
        iamProvider.resetTrustStore();
    }

    @Override
    public void resetSecurityProfiles() {
        getIAMProvider();
        iamProvider.resetSecurityProfiles();
    }

    @Override
    public boolean isTrustStoreChangedOnDisk() {
        return iamProvider.isTrustStoreChanged();
    }

    @Override
    public boolean isKeyStoreChangedOnDisk() {
        return iamProvider.isKeyStoreChanged();
    }

    @Override
    public void refreshTrustedLists() {
        iamProvider.refreshTrustedLists();
    }

    protected void getIAMProvider() {
        String identifier = getIamAuthenticationIdentifier();
        if (DEFAULT_AUTHENTICATION_SPI.equals(identifier) && domainCryptoServiceSpiList.size() > 1) {
            LOG.warn("A custom authentication implementation has been provided but property:[{}}] is configured with default value:[{}]",
                    DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER, identifier);
        }
        final List<DomainCryptoServiceSpi> providerList = domainCryptoServiceSpiList.stream().
                filter(domainCryptoServiceSpi -> StringUtils.equals(identifier, domainCryptoServiceSpi.getIdentifier())).
                collect(Collectors.toList());

        if (LOG.isDebugEnabled()) {
            LOG.debug("Authentication spi:");
            providerList.forEach(domainCryptoServiceSpi -> LOG.debug(" identifier:[{}] for class:[{}]", domainCryptoServiceSpi.getIdentifier(), domainCryptoServiceSpi.getClass()));
        }

        if (providerList.size() > 1) {
            throw new IllegalStateException(String.format("More than one authentication service provider for identifier:[%s]", identifier));
        }
        if (providerList.isEmpty()) {
            throw new IllegalStateException(String.format("No authentication service provider found for given identifier:[%s]", identifier));
        }

        iamProvider = providerList.get(0);
        iamProvider.setDomain(new DomainSpi(domain.getCode(), domain.getName()));

        LOG.info("Active IAM provider identifier:[{}] for domain:[{}]", iamProvider.getIdentifier(), domain.getName());
    }

    protected Boolean isTrustValidationEnabled() {
        return domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_EXTENSION_IAM_TRUST_ENABLED);
    }

    protected String getIamAuthenticationIdentifier() {
        return domibusPropertyProvider.getProperty(domain, DOMIBUS_EXTENSION_IAM_AUTHENTICATION_IDENTIFIER);
    }

}
