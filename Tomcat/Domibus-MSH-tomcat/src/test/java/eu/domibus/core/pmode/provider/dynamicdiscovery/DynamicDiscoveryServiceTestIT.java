package eu.domibus.core.pmode.provider.dynamicdiscovery;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.type.TypeReference;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.crypto.SameResourceCryptoException;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.pki.KeystorePersistenceService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeArchiveInfo;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.pmode.PModeService;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.property.DomibusPropertyManager;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.scheduler.DomibusQuartzStatusService;
import eu.domibus.api.security.AuthenticationException;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.Identifier;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.common.model.parties.DynamicIdentifier;
import eu.domibus.common.model.parties.DynamicParty;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpiException;
import eu.domibus.core.certificate.CertificateTestUtils;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.crypto.DomainCryptoServiceFactory;
import eu.domibus.core.crypto.DomainCryptoServiceImpl;
import eu.domibus.core.crypto.ReloadTruststoreCommandTask;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.crypto.spi.CryptoSpiException;
import eu.domibus.core.crypto.spi.DefaultAuthorizationServiceSpiImpl;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.MessageSenderErrorHandler;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.jms.JMSManagerImpl;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.dictionary.NotificationStatusDao;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.party.PartyResponseRo;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.core.pmode.provider.ConfigurationLockContainer;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.PModeProviderFactoryImpl;
import eu.domibus.core.util.DateUtilImpl;
import eu.domibus.ext.exceptions.PartyExtServiceException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.test.common.MessageTestUtility;
import eu.domibus.test.common.PKIUtil;
import eu.domibus.web.rest.ResourceTestingHelper;
import eu.europa.ec.dynamicdiscovery.core.extension.IExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis10.OasisSMP10Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20ServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.peppol.PeppolSMPExtension;
import eu.europa.ec.dynamicdiscovery.core.locator.IMetadataLocator;
import eu.europa.ec.dynamicdiscovery.core.locator.impl.DefaultBDXRLocator;
import eu.europa.ec.dynamicdiscovery.core.locator.impl.StaticMapMetadataLocator;
import eu.europa.ec.dynamicdiscovery.core.reader.impl.DefaultBDXRReader;
import eu.europa.ec.dynamicdiscovery.exception.TechnicalException;
import eu.europa.ec.dynamicdiscovery.model.SMPEndpoint;
import eu.europa.ec.dynamicdiscovery.model.identifiers.SMPProcessIdentifier;
import eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.RandomUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.jms.Connection;
import javax.jms.JMSException;
import javax.jms.Message;
import javax.jms.MessageConsumer;
import javax.jms.Session;
import javax.jms.Topic;
import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryServicePEPPOLConfigurationMockup.*;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
public class DynamicDiscoveryServiceTestIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryServiceTestIT.class);
    public static final String DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION = "dataset/pmode/PModeDynamicDiscovery.xml";
    public static final String DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_ONLY = "dataset/pmode/PModeDynamicDiscoverySignOnly.xml";

    public static final String CERTIFICATE_POLICY_ANY = "2.5.29.32.0";
    public static final String CERTIFICATE_POLICY_QCP_NATURAL = "0.4.0.194112.1.0";
    public static final String CERTIFICATE_POLICY_QCP_LEGAL = "0.4.0.194112.1.1";
    public static final String CERTIFICATE_POLICY_QCP_NATURAL_QSCD = "0.4.0.194112.1.2";
    public static final String CERTIFICATE_POLICY_QCP_LEGAL_QSCD = "0.4.0.194112.1.3";
    public static final String KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12 = "keystores/gateway_truststore_dyn_disc.p12";
    public static final String KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12_PASSWORD = "test123";
    private static final String AP_PARTY_ID_TYPE = "urn:fdc:peppol.eu:2017:identifiers:ap";

    PKIUtil pkiUtil = new PKIUtil();

    @Autowired
    MultiDomainPModeProvider multiDomainPModeProvider;

    @Autowired
    SignalService signalService;

    @Autowired
    protected DomainContextProvider domainContextProvider;

    @Autowired
    DomibusPropertyManager domibusPropertyProvider;

    @Autowired
    MultiDomainCryptoService multiDomainCertificateProvider;

    @Autowired
    KeystorePersistenceService keystorePersistenceService;

    @Autowired
    SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    DefaultAuthorizationServiceSpiImpl authorizationService;

    @Autowired
    DynamicPartyNameGenerator dynamicPartyNameGenerator;

    @Autowired
    SecurityProfileService securityProfileService;

    @Autowired
    DynamicDiscoveryCertificateResolver certificateResolver;

    @Autowired
    DynamicDiscoveryEndpointValidator endpointValidator;

    @Autowired
    DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;

    @Autowired
    DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    @Autowired
    DynamicDiscoveryCertificateCleanupService dynamicDiscoveryCertificateCleanupService;

    @Autowired
    DynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask dynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask;

    @Autowired
    DynamicDiscoveryDeletePmodePartiesCommandTask dynamicDiscoveryDeletePmodePartiesCommandTask;

    @Autowired
    DynamicDiscoveryClearEndpointCacheCommandTask dynamicDiscoveryClearEndpointCacheCommandTask;

    @Autowired
    DynamicDiscoveryAssertionUtil dynamicDiscoveryAssertionUtil;

    @Autowired
    CertificateTestUtils certificateTestUtils;

    //injected mock from DynamicDiscoveryServicePEPPOLConfigurationMockup
    @Autowired
    DynamicDiscoveryServicePEPPOL dynamicDiscoveryService;

    //real instance(no mock)
    @Autowired
    DynamicDiscoveryServiceRealInstance dynamicDiscoveryServiceRealInstance;

    @Autowired
    private PeppolDynamicDiscoveryServiceRealInstance dynamicDiscoveryServicePEPPOL;

    @Autowired
    protected PModeProviderFactoryImpl pModeProviderFactory;

    @Autowired
    protected MSHDispatcher mshDispatcher;

    @Autowired
    @Qualifier("messageSenderErrorHandler")
    protected MessageSenderErrorHandler messageSenderErrorHandler;

    @Autowired
    NotificationStatusDao notificationStatusDao;

    @Autowired
    DynamicPartyDao dynamicPartyDao;

    @Autowired
    PModeService pModeService;

    @Autowired
    PartyService partyService;

    @Autowired
    protected DomibusLocalCacheService domibusLocalCacheService;

    @Autowired
    ResourceTestingHelper resourceTestingHelper;

    @Autowired
    DataSource dataSource;

    @Autowired
    ApplicationContext applicationContext;

    @Autowired
    TruststoreReferenceReporter truststoreReferenceReporter;

    @Autowired
    @Qualifier("transactionManager")
    PlatformTransactionManager partyRemovalTransactionManager;

    @Autowired
    @Qualifier("jmsSender")
    JmsTemplate clusterJmsSender;

    @Autowired
    Topic clusterCommandTopic;

    private Map<Domain, byte[]> originalPmodeByDomain;
    private KeyStoreContentInfo originalRedKeystore;
    private KeyStoreContentInfo originalDefaultTruststore;
    private String originalRedPrivateKeyAlias;
    private boolean redKeystoreReplaced;

//    @Mock
//    private ConsoleAppender<ILoggingEvent> mockAppender;
//
//    @Captor
//    private ArgumentCaptor<ILoggingEvent> logCaptor;

    private void initializePmodeAndProperties(String pmodeFilePath) throws XmlProcessingException, IOException {
        uploadPMode(SERVICE_PORT, pmodeFilePath, null);

        domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, true);
        setClusteredProperty(true);

        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION, DynamicDiscoveryClientSpecification.PEPPOL.getName());
        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4, "peppol-transport-as4-v2_0");
    }

    @AfterEach
    public void clean() {
        // MockMvc clears request authentication; restore the test administrator for PMode cleanup.
        setAuth();
        try {
            domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION, DynamicDiscoveryClientSpecification.OASIS.getName());
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, false);
            setClusteredProperty(false);
            domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4, "bdxr-transport-ebms3-as4-v1p0");
        } finally {
            restoreMultiTenantTestState();
        }
    }

    //start tests

    /** Real domain stores and DDC registration; this tests reporting, not historical orphan provenance. */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void startupTruststoreReportPreservesEntriesAndSeparatesDomains(boolean profilesActive) throws Exception {
        final Domain red = new Domain("red", "red");
        final String finalRecipient = "0208:step14-reference-report";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN, red));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        domainContextProvider.setCurrentDomain(red);
        final KeyStoreContentInfo redTruststore = multiDomainCertificateProvider.getTrustStoreContent(red);
        redTruststore.setFileName("gateway_truststore.p12");
        domainContextProvider.setCurrentDomain(DOMAIN);
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final String defaultAlias = "reference_report_default";
        final String redAlias = "reference_report_red";
        final Logger logger = (Logger) LoggerFactory.getLogger(TruststoreReferenceReporter.class);
        final Level originalLevel = logger.getLevel();
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(Level.INFO);
        logger.addAppender(appender);
        try {
            domainContextProvider.setCurrentDomain(red);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("blue_gw", "red_gw"));
            domainContextProvider.setCurrentDomain(DOMAIN);
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, profilesActive);
            final String transportProfile = profilesActive ? "bdxr-transport-ebms3-as4-v1p0" : TRANSPORT_PROFILE;
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, transportProfile, PROCESS_IDENTIFIER,
                    participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates());
            doLookupForFinalRecipient(finalRecipient);

            final X509Certificate certificate = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1739214), "CN=reference-report,OU=Domibus,O=eDelivery,C=EU");
            // Equal certificate bytes under separate aliases are not a reason to delete either entry.
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, certificate, defaultAlias, true);
            final List<StoreEntry> defaultEntries = multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN);
            domainContextProvider.setCurrentDomain(red);
            multiDomainCertificateProvider.addCertificateToTrustStore(red, certificate, redAlias, true);
            final List<StoreEntry> redEntries = multiDomainCertificateProvider.getTrustStoreEntries(red);
            domainContextProvider.setCurrentDomain(DOMAIN);
            final Map<Domain, byte[]> pmodesBefore = captureCurrentPmodes(List.of(DOMAIN, red));
            final DynamicDiscoveryLookupEntity lookupBefore = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookupBefore);
            final String partyName = lookupBefore.getPartyName();
            assertNotNull(dynamicPartyDao.findDynamicParty(partyName));
            final Set<String> protectedAliases = applicationContext.getBean(DynamicPartyCertificateAliases.class)
                    .getProtectedAliases(Collections.emptySet());
            final SecurityProfileConfiguration profile = profilesActive
                    ? securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa") : null;
            for (String alias : applicationContext.getBean(DynamicPartyCertificateAliases.class).getAliasesForProfile(partyName, profile)) {
                assertTrue(protectedAliases.contains(alias));
                assertNotNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, alias));
            }

            truststoreReferenceReporter.reportAtStartup();

            assertEquals(DOMAIN, domainContextProvider.getCurrentDomain(), "Domain fan-out must preserve caller context");
            assertReferenceReportEntry(appender.list, defaultEntries, defaultAlias, DOMAIN);
            assertReferenceReportEntry(appender.list, redEntries, redAlias, red);
            for (ILoggingEvent event : appender.list) {
                final String message = event.getFormattedMessage();
                if (message.startsWith("AS4 truststore alias [") && message.contains("domain [" + DOMAIN + "]")) {
                    for (String protectedAlias : protectedAliases) {
                        assertFalse(message.startsWith("AS4 truststore alias [" + protectedAlias + "]"), message);
                    }
                }
            }
            assertEquals(new HashSet<>(defaultEntries), new HashSet<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN)));
            domainContextProvider.setCurrentDomain(red);
            assertEquals(new HashSet<>(redEntries), new HashSet<>(multiDomainCertificateProvider.getTrustStoreEntries(red)));
            final Map<Domain, byte[]> pmodesAfter = captureCurrentPmodes(List.of(DOMAIN, red));
            for (Domain domain : List.of(DOMAIN, red)) {
                assertArrayEquals(pmodesBefore.get(domain), pmodesAfter.get(domain));
            }
            assertEquals(partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getPartyName());
            assertNotNull(dynamicPartyDao.findDynamicParty(partyName));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
            appender.stop();
            domainContextProvider.setCurrentDomain(DOMAIN);
            try {
                deleteAllFinalRecipients();
                multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName(PARTY_NAME_20)));
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                        getFinalRecipientCacheKey(finalRecipient));
                lookupCounter.remove(finalRecipient);
                participantConfigurations.remove(finalRecipient);
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
                try {
                    domainContextProvider.setCurrentDomain(red);
                    multiDomainCertificateProvider.replaceTrustStore(red, redTruststore);
                } catch (SameResourceCryptoException ex) {
                    LOG.info("Red truststore already matches its reference-report test backup", ex);
                } finally {
                    domainContextProvider.setCurrentDomain(DOMAIN);
                }
            }
        }
    }

    private void assertReferenceReportEntry(List<ILoggingEvent> events, List<StoreEntry> entries,
                                            String alias, Domain domain) {
        final StoreEntry entry = entries.stream().filter(candidate -> alias.equals(candidate.getName())).findFirst().orElseThrow();
        int reports = 0;
        for (ILoggingEvent event : events) {
            final String message = event.getFormattedMessage();
            if (!message.startsWith("AS4 truststore alias [" + alias + "]")) {
                continue;
            }
            reports++;
            assertEquals(Level.INFO, event.getLevel());
            assertTrue(message.contains("SHA-256 [" + entry.getFingerprints() + "]"), message);
            assertTrue(message.contains("domain [" + domain + "]"), message);
            assertTrue(message.contains("DDC origin is not established. No changes made."), message);
        }
        assertEquals(1, reports, "Expected one domain-specific report for " + alias);
    }

    @Test
    public void lookupFinalRecipientRegisteredOnTheSameAccessPointAsTheSender() throws EbMS3Exception, XmlProcessingException, IOException {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        certificateTestUtils.resetTruststore(KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12, KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12_PASSWORD);

        //clean up
        cleanBeforeLookup();

        // Define the static gateway with the URL published in SMP for this final recipient.
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                Map.of("http://localhost:8080/domibus/services/msh",
                        participantConfigurations.get(FINAL_RECIPIENT10).getEndpoint().getAddress()));

        //get the party identifying our Access Point
        final Party gatewayParty = multiDomainPModeProvider.getGatewayParty();
        final String gatewayPartyName = gatewayParty.getName();
        String expectedGatewayParty = "blue_gw";
        assertEquals(expectedGatewayParty, gatewayPartyName);
        final long gatewayPartyId = gatewayParty.getEntityId();
        final String gatewayEndpoint = gatewayParty.getEndpoint();
        final List<String> gatewayIdentifiers = gatewayParty.getIdentifiers().stream()
                .map(identifier -> identifier.getPartyId()).sorted().toList();
        final List<Map<String, Object>> gatewayRows = readPartyRows("test_domain1", expectedGatewayParty);
        final Map<String, List<String>> associationsBefore = captureProcessPartyAssociations();
        final List<StoreEntry> certificatesBefore = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(FINAL_RECIPIENT10).getPartyName();
        LOG.info("---first lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT10, finalRecipient1PartyName);
        //we expect the party blue_gw certificate is not added in the truststore because it already exists
        // The static gateway keeps its associations; the process permits a dynamic responder.
        final UserMessage discoveredMessage = buildUserMessage(FINAL_RECIPIENT10);
        final DynamicDiscoveryPModeProvider provider =
                (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        provider.lookupAndUpdateConfigurationForToPartyId(getFinalRecipientCacheKey(FINAL_RECIPIENT10),
                discoveredMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
        assertEquals(associationsBefore, captureProcessPartyAssociations(),
                "Fresh FINAL_RECIPIENT discovery must not change static receiver associations");
        assertEquals(certificatesBefore, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
        assertEquals(finalRecipient1PartyName, discoveredMessage.getPartyInfo().getToParty());
        assertEquals(AP_PARTY_ID_TYPE, discoveredMessage.getPartyInfo().getTo().getToPartyId().getType());
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(2);
        dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheListOfPartiesFromPmode(1, expectedGatewayParty);
        dynamicDiscoveryAssertionUtil.verifyThatDynamicDiscoveryLookupWasAddedInTheDatabase(1, FINAL_RECIPIENT10, finalRecipient1PartyName);
        final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                buildUserMessage(FINAL_RECIPIENT10), MSHRole.SENDING, ProcessingType.PUSH, null,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT);
        assertEquals(expectedGatewayParty, exchange.getReceiverParty());
        assertEquals(associationsBefore, captureProcessPartyAssociations(),
                "Cached FINAL_RECIPIENT PUSH resolution must not change static receiver associations");
        assertTrue(multiDomainPModeProvider.findAllProcesses().stream()
                .allMatch(process -> process.getResponderParties().isEmpty()),
                "Static reuse must resolve the exchange without adding responder associations");

        final List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntries = dynamicDiscoveryLookupDao.findAll();
        assertEquals(1, dynamicDiscoveryLookupEntries.size());
        final DynamicDiscoveryLookupEntity dynamicDiscoveryLookupEntity = dynamicDiscoveryLookupEntries.get(0);
        assertEquals(expectedGatewayParty, dynamicDiscoveryLookupEntity.getPartyName());

        // Discovery reuses the configured static gateway without changing it.
        assertStaticParty(gatewayPartyId, expectedGatewayParty, gatewayEndpoint, gatewayIdentifiers);
        assertEquals(gatewayRows, readPartyRows("test_domain1", expectedGatewayParty));

        //we create a date in the future so that the call below deletes all entries
        Date dateLimit = DateUtils.addHours(new Date(), 1);
        dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(dateLimit, () -> false);

        // Cleanup preserves the static gateway without adding responder associations.
        assertStaticParty(gatewayPartyId, expectedGatewayParty, gatewayEndpoint, gatewayIdentifiers);
        assertEquals(gatewayRows, readPartyRows("test_domain1", expectedGatewayParty));
        assertTrue(multiDomainPModeProvider.findAllProcesses().stream()
                .allMatch(process -> process.getResponderParties().isEmpty()),
                "Cleanup must preserve the static gateway's configured process associations");
        assertEquals(associationsBefore, captureProcessPartyAssociations());
        assertEquals(certificatesBefore, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

    }

    /**
     * EDELIVERY-17392: discovery cleanup must preserve a static gateway and its certificate alias.
     * Only the remote SMP lookup is replaced; no AS4 message is transmitted.
     */
    @Test
    public void lookupFinalRecipientInAnotherDomainWithSharedCertificateCleanupPreservesStaticCertificate() throws Exception {
        final Domain red = new Domain("red", "red");
        final String finalRecipient = "0208:17331";
        final String secondFinalRecipient = "0208:17335";
        final String partyName = "blue_gw";
        final String senderIdentifier = "domibus-blue";
        final String partnerIdentifier = "domibus-red";
        final String redEndpoint = "http://localhost:8080/domibus/services/msh?domain=red";
        // The local static definition uses the URL published in SMP for the first final recipient;
        // the second final recipient below is published with another URL.
        final String blueEndpoint = redEndpoint;
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN, red));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        originalRedKeystore = multiDomainCertificateProvider.getKeyStoreContent(red);
        originalRedKeystore.setFileName("gateway_keystore.p12");
        final KeyStoreContentInfo sharedKeystore = multiDomainCertificateProvider.getKeyStoreContent(DOMAIN);
        sharedKeystore.setFileName("gateway_keystore.p12");
        originalRedPrivateKeyAlias = domibusPropertyProvider.getProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);

        try {
            domainContextProvider.setCurrentDomain(red);
            domibusPropertyProvider.setProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, partyName);
            multiDomainCertificateProvider.replaceKeyStore(red, sharedKeystore);
            redKeystoreReplaced = true;
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", redEndpoint,
                            "</initiatorParties>", "</initiatorParties><responderParties><responderParty name=\"blue_gw\"/></responderParties>"));
            final Party redParty = multiDomainPModeProvider.getGatewayParty();
            final long redPartyId = redParty.getEntityId();
            final List<Map<String, Object>> redRows = readSharedCertificatePartyRows("test_domain2");
            assertStaticSharedCertificateParty(redPartyId, redEndpoint, List.of(partyName));

            domainContextProvider.setCurrentDomain(DOMAIN);
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            // Retain the certificate-derived identifier as well as an original sender alias.
            // Both are valid before discovery; the old update discards the sender alias.
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", blueEndpoint,
                            "<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>",
                            "<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>"
                                    + "<identifier partyId=\"domibus-blue\" partyIdType=\"partyTypeUrn\"/>",
                            "</parties>", "<party name=\"red_gw\" endpoint=\"" + redEndpoint + "\" allowChunking=\"false\">"
                                    + "<identifier partyId=\"domibus-red\" partyIdType=\"partyTypeUrn\"/>"
                                    + "</party></parties>",
                            "</businessProcesses>", "<process name=\"incomingStaticProcess\" mep=\"oneway\" binding=\"push\" "
                                    + "initiatorRole=\"defaultSenderRole\" responderRole=\"defaultReceiverRole\">"
                                    + "<initiatorParties><initiatorParty name=\"red_gw\"/></initiatorParties>"
                                    + "<responderParties><responderParty name=\"blue_gw\"/></responderParties>"
                                    + "<legs><leg name=\"pushTestcase1tc1Action\"/></legs>"
                                    + "</process></businessProcesses>"));
            deleteAllFinalRecipients();
            refreshPmode();
            final Party blueParty = multiDomainPModeProvider.getGatewayParty();
            final long bluePartyId = blueParty.getEntityId();
            final List<Map<String, Object>> blueRows = readSharedCertificatePartyRows("test_domain1");
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));

            final X509Certificate sharedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, partyName);
            assertNotNull(sharedCertificate);
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromKeystore(red, partyName));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName));
            assertNotNull(multiDomainCertificateProvider.getPrivateKey(DOMAIN, partyName, "test123"));
            assertArrayEquals(multiDomainCertificateProvider.getPrivateKey(DOMAIN, partyName, "test123").getEncoded(),
                    multiDomainCertificateProvider.getPrivateKey(red, partyName, "test123").getEncoded());
            assertNotEquals(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_DATABASE_SCHEMA),
                    domibusPropertyProvider.getProperty(red, DOMIBUS_DATABASE_SCHEMA));

            participantConfigurations.put(finalRecipient, new FinalRecipientConfiguration(sharedCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpoint(PROCESS_IDENTIFIER, TRANSPORT_PROFILE, redEndpoint, sharedCertificate), partyName));
            resetLookupCounter(finalRecipient);
            final UserMessage message = buildUserMessage(finalRecipient);
            message.getPartyInfo().getFrom().getFromPartyId().setValue(senderIdentifier);
            assertNull(message.getPartyInfo().getTo().getToPartyId(), "The recipient AP must be discovered");

            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

            assertEquals(1, getLookupCounter(finalRecipient), "The outgoing flow must execute the SMP lookup");
            assertEquals(partyName, message.getPartyInfo().getToParty(), "Discovery must derive the colliding party name from the certificate");
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup);
            assertEquals(partyName, lookup.getPartyName());
            assertEquals(redEndpoint, lookup.getFinalRecipientUrl());
            assertEquals(redEndpoint, pModeService.getReceiverPartyEndpoint(partyName, blueEndpoint, false,
                    buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(blueRows, readSharedCertificatePartyRows("test_domain1"));
            assertOnlyStaticPartyHasIdentifier("test_domain1", partyName, partyName);

            // A fresh submission must still resolve the original sender after discovery.
            final UserMessage subsequentMessage = buildUserMessage(finalRecipient);
            subsequentMessage.getPartyInfo().getFrom().getFromPartyId().setValue(senderIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(subsequentMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(1, getLookupCounter(finalRecipient), "The second submission should reuse the lookup");

            final String secondRedEndpoint = "http://localhost:8080/domibus/services/msh?domain=red&recipient=17335";
            participantConfigurations.put(secondFinalRecipient, new FinalRecipientConfiguration(sharedCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpoint(PROCESS_IDENTIFIER, TRANSPORT_PROFILE,
                            secondRedEndpoint, sharedCertificate), partyName));
            resetLookupCounter(secondFinalRecipient);
            final UserMessage secondMessage = buildUserMessage(secondFinalRecipient);
            secondMessage.getPartyInfo().getFrom().getFromPartyId().setValue(senderIdentifier);
            // EDELIVERY-17741: the URL is not compared with the static party, so a second final recipient may publish another URL.
            // Each final recipient is sent to its own published URL; the static gateway stays unchanged.
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(secondMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(1, getLookupCounter(secondFinalRecipient));
            assertEquals(partyName, secondMessage.getPartyInfo().getToParty());
            final DynamicDiscoveryLookupEntity secondLookup = dynamicDiscoveryLookupDao.findByFinalRecipient(secondFinalRecipient);
            assertNotNull(secondLookup);
            assertEquals(partyName, secondLookup.getPartyName());
            assertEquals(secondRedEndpoint, secondLookup.getFinalRecipientUrl());
            assertEquals(secondRedEndpoint, pModeService.getReceiverPartyEndpoint(partyName, blueEndpoint, false,
                    buildUserMessage(secondFinalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(redEndpoint, pModeService.getReceiverPartyEndpoint(partyName, blueEndpoint, false,
                    buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(blueRows, readSharedCertificatePartyRows("test_domain1"));

            // An incoming exchange addressed to the original static identifier must still resolve as well.
            final UserMessage incomingMessage = buildStaticUserMessage(finalRecipient, partnerIdentifier, senderIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(incomingMessage, MSHRole.RECEIVING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

            // Reload from persistence and verify the original sender identity remains usable.
            refreshPmode();
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(partyName, pModeService.findPartyName(senderIdentifier, "urn:fdc:peppol.eu:2017:identifiers:ap"));
            assertOnlyStaticPartyHasIdentifier("test_domain1", partyName, partyName);

            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(
                    DateUtils.addHours(new Date(), 1), () -> false);
            // The lookups that route these final recipients to the static gateway are kept by the cleanup.
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient));
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(secondFinalRecipient));
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(blueRows, readSharedCertificatePartyRows("test_domain1"));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName),
                    "Cleanup must preserve the static gateway's truststore alias");
            assertOnlyStaticPartyHasIdentifier("test_domain1", partyName, partyName);

            refreshPmode();
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(blueRows, readSharedCertificatePartyRows("test_domain1"));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName));
            assertOnlyStaticPartyHasIdentifier("test_domain1", partyName, partyName);

            // A repeated cleanup attempt must be idempotent for the static configuration.
            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(
                    DateUtils.addHours(new Date(), 1), () -> false);
            assertStaticSharedCertificateParty(bluePartyId, blueEndpoint, List.of(partyName, senderIdentifier));
            assertEquals(blueRows, readSharedCertificatePartyRows("test_domain1"));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName));

            final UserMessage postCleanupIncomingMessage = buildStaticUserMessage(finalRecipient, partnerIdentifier, senderIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(postCleanupIncomingMessage, MSHRole.RECEIVING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

            domainContextProvider.setCurrentDomain(red);
            assertStaticSharedCertificateParty(redPartyId, redEndpoint, List.of(partyName));
            assertEquals(redRows, readSharedCertificatePartyRows("test_domain2"));
            assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient), "A's lookup must not appear in B's schema");
            refreshPmode();
            assertStaticSharedCertificateParty(redPartyId, redEndpoint, List.of(partyName));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            participantConfigurations.remove(secondFinalRecipient);
            lookupCounter.remove(secondFinalRecipient);
            try {
                domainContextProvider.setCurrentDomain(DOMAIN);
                deleteAllFinalRecipients();
            } finally {
                domainContextProvider.setCurrentDomain(DOMAIN);
            }
        }
    }

    /**
     * EDELIVERY-17392: discovery cleanup must preserve a static receiver in the active PMode
     * and preserve its certificate alias.
     */
    @Test
    public void lookupFinalRecipientInAnotherDomainWithSharedCertificateCleanupPreservesStaticReceiver() throws Exception {
        final Domain red = new Domain("red", "red");
        final String finalRecipient = "0208:17332";
        final String senderIdentifier = "domibus-blue";
        final String receiverPartyName = "red_gw";
        final String receiverIdentifier = "domibus-red";
        final String discoveredReceiverEndpoint = "http://localhost:8080/domibus/services/msh?domain=red";
        final String staticReceiverEndpoint = discoveredReceiverEndpoint;
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN, red));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        originalRedKeystore = multiDomainCertificateProvider.getKeyStoreContent(red);
        originalRedKeystore.setFileName("gateway_keystore.p12");
        final KeyStoreContentInfo sharedKeystore = multiDomainCertificateProvider.getKeyStoreContent(DOMAIN);
        sharedKeystore.setFileName("gateway_keystore.p12");
        originalRedPrivateKeyAlias = domibusPropertyProvider.getProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);

        try {
            domainContextProvider.setCurrentDomain(red);
            domibusPropertyProvider.setProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, receiverPartyName);
            multiDomainCertificateProvider.replaceKeyStore(red, sharedKeystore);
            redKeystoreReplaced = true;
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("blue_gw", receiverPartyName,
                            "http://localhost:8080/domibus/services/msh", discoveredReceiverEndpoint));
            final Party redParty = multiDomainPModeProvider.getGatewayParty();
            final long redPartyId = redParty.getEntityId();
            final List<Map<String, Object>> redRows = readPartyRows("test_domain2", receiverPartyName);
            assertStaticParty(redPartyId, receiverPartyName, discoveredReceiverEndpoint, List.of(receiverPartyName));

            domainContextProvider.setCurrentDomain(DOMAIN);
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>",
                                    "<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>"
                                            + "<identifier partyId=\"domibus-blue\" partyIdType=\"partyTypeUrn\"/>",
                            "</parties>", "<party name=\"red_gw\" endpoint=\"" + staticReceiverEndpoint + "\" allowChunking=\"false\">"
                                    + "<identifier partyId=\"red_gw\" partyIdType=\"partyTypeUrn\"/>"
                                    + "<identifier partyId=\"domibus-red\" partyIdType=\"partyTypeUrn\"/>"
                                    + "</party></parties>"));
            deleteAllFinalRecipients();
            refreshPmode();

            final Party staticReceiver = multiDomainPModeProvider.getCurrentPModeProvider().getPartyByName(receiverPartyName);
            assertNotNull(staticReceiver);
            final long staticReceiverId = staticReceiver.getEntityId();
            final List<Map<String, Object>> staticReceiverRows = readPartyRows("test_domain1", receiverPartyName);
            assertStaticParty(staticReceiverId, receiverPartyName, staticReceiverEndpoint,
                    List.of(receiverIdentifier, receiverPartyName));

            final X509Certificate sharedReceiverCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, receiverPartyName);
            assertNotNull(sharedReceiverCertificate);
            assertEquals(sharedReceiverCertificate, multiDomainCertificateProvider.getCertificateFromKeystore(red, receiverPartyName));
            assertNotEquals(domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_DATABASE_SCHEMA),
                    domibusPropertyProvider.getProperty(red, DOMIBUS_DATABASE_SCHEMA));

            participantConfigurations.put(finalRecipient, new FinalRecipientConfiguration(sharedReceiverCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpoint(PROCESS_IDENTIFIER, TRANSPORT_PROFILE,
                            discoveredReceiverEndpoint, sharedReceiverCertificate), receiverPartyName));
            resetLookupCounter(finalRecipient);

            final UserMessage discoveredMessage = buildUserMessage(finalRecipient);
            discoveredMessage.getPartyInfo().getFrom().getFromPartyId().setValue(senderIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(discoveredMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(1, getLookupCounter(finalRecipient), "The outgoing flow must execute the SMP lookup");
            assertEquals(receiverPartyName, discoveredMessage.getPartyInfo().getToParty());
            assertEquals(discoveredReceiverEndpoint, pModeService.getReceiverPartyEndpoint(receiverPartyName,
                    staticReceiverEndpoint, false, buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));

            // This is the user-visible impact check: the receiver's original static alias must still work.
            final UserMessage staticMessage = buildStaticUserMessage(finalRecipient, senderIdentifier, receiverIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(staticMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            assertEquals(receiverPartyName, pModeService.findPartyName(receiverIdentifier,
                    "urn:fdc:peppol.eu:2017:identifiers:ap"));

            assertStaticParty(staticReceiverId, receiverPartyName, staticReceiverEndpoint,
                    List.of(receiverIdentifier, receiverPartyName));
            assertEquals(staticReceiverRows, readPartyRows("test_domain1", receiverPartyName));
            assertOnlyStaticPartyHasIdentifier("test_domain1", receiverPartyName, receiverPartyName);

            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(
                    DateUtils.addHours(new Date(), 1), () -> false);
            // The lookup that routes this final recipient to the static receiver is kept by the cleanup.
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient));
            assertStaticParty(staticReceiverId, receiverPartyName, staticReceiverEndpoint,
                    List.of(receiverIdentifier, receiverPartyName));
            assertEquals(staticReceiverRows, readPartyRows("test_domain1", receiverPartyName));
            assertEquals(sharedReceiverCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, receiverPartyName),
                    "Cleanup must preserve the static receiver's certificate alias");

            refreshPmode();
            assertStaticParty(staticReceiverId, receiverPartyName, staticReceiverEndpoint,
                    List.of(receiverIdentifier, receiverPartyName));
            assertEquals(staticReceiverRows, readPartyRows("test_domain1", receiverPartyName));
            assertEquals(sharedReceiverCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, receiverPartyName));

            // A repeated cleanup attempt must be idempotent for the static configuration.
            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(
                    DateUtils.addHours(new Date(), 1), () -> false);
            assertStaticParty(staticReceiverId, receiverPartyName, staticReceiverEndpoint,
                    List.of(receiverIdentifier, receiverPartyName));
            assertEquals(staticReceiverRows, readPartyRows("test_domain1", receiverPartyName));
            assertEquals(sharedReceiverCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, receiverPartyName));

            final UserMessage postCleanupStaticMessage = buildStaticUserMessage(finalRecipient, senderIdentifier, receiverIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(postCleanupStaticMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

            domainContextProvider.setCurrentDomain(red);
            assertStaticParty(redPartyId, receiverPartyName, discoveredReceiverEndpoint, List.of(receiverPartyName));
            assertEquals(redRows, readPartyRows("test_domain2", receiverPartyName));
            assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient), "A's lookup must not appear in B's schema");
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            try {
                domainContextProvider.setCurrentDomain(DOMAIN);
                deleteAllFinalRecipients();
            } finally {
                domainContextProvider.setCurrentDomain(DOMAIN);
            }
        }
    }

    /**
     * EDELIVERY-17741: two tenants share one access point identity and certificate, and each final recipient's
     * SMP record publishes the URL of the tenant that hosts it. The sending tenant resolves both final recipients
     * to its own static gateway party, sends each to its published URL and leaves the PMode and truststore unchanged.
     * The tenant under test is the default test domain with the tenant-a URL; the other tenant is represented by
     * the tenant-b URL in SMP. Only the remote SMP lookup is replaced; no AS4 message is transmitted.
     */
    @Test
    public void sharedLocalAccessPointAcceptsFinalRecipientsPublishedWithDifferentTenantUrls() throws Exception {
        final String sameTenantRecipient = "0208:17741";
        final String otherTenantRecipient = "0208:17742";
        final String localAccessPointName = "blue_gw";
        final String localTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-a";
        final String otherTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-b";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", localTenantEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();

            // Both tenants trust the access point's own certificate under the gateway alias.
            final X509Certificate sharedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, localAccessPointName);
            assertNotNull(sharedCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sharedCertificate, localAccessPointName, true);

            final Party localAccessPoint = multiDomainPModeProvider.getGatewayParty();
            assertEquals(localAccessPointName, localAccessPoint.getName());
            final long localAccessPointId = localAccessPoint.getEntityId();
            final List<Map<String, Object>> partyRowsBefore = readPartyRows("test_domain1", localAccessPointName);
            final Map<String, List<String>> associationsBefore = captureProcessPartyAssociations();
            final List<StoreEntry> certificatesBefore = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

            publishFinalRecipient(sameTenantRecipient, localAccessPointName, localTenantEndpoint, sharedCertificate);
            publishFinalRecipient(otherTenantRecipient, localAccessPointName, otherTenantEndpoint, sharedCertificate);

            // First sends perform the SMP lookup; the repeated sends reuse the cached lookup.
            for (int send = 1; send <= 2; send++) {
                assertFinalRecipientIsSentToPublishedUrl(sameTenantRecipient, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
                assertFinalRecipientIsSentToPublishedUrl(otherTenantRecipient, localAccessPointName, localTenantEndpoint, otherTenantEndpoint);
            }
            assertEquals(1, getLookupCounter(sameTenantRecipient), "The repeated send must reuse the cached lookup");
            assertEquals(1, getLookupCounter(otherTenantRecipient), "The repeated send must reuse the cached lookup");

            // No PMode or truststore change between sends.
            assertStaticParty(localAccessPointId, localAccessPointName, localTenantEndpoint, List.of(localAccessPointName));
            assertEquals(partyRowsBefore, readPartyRows("test_domain1", localAccessPointName));
            assertEquals(associationsBefore, captureProcessPartyAssociations());
            assertEquals(certificatesBefore, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
        } finally {
            unpublishFinalRecipients(List.of(sameTenantRecipient, otherTenantRecipient));
        }
    }

    /**
     * EDELIVERY-17741: the shared access point certificate is renewed with the same CN and a new key pair while
     * the sending tenant's truststore still holds the previous certificate. Discovery replaces the truststore
     * entry only when SMP publishes the certificate of the active local key pair. A lookup cached before the
     * renewal and an SMP record that still publishes the previous certificate never restore the previous certificate.
     * The renewal is represented by a truststore entry that differs from the local key pair certificate.
     * Only the remote SMP lookup is replaced; no AS4 message is transmitted.
     */
    @Test
    public void renewedSharedLocalAccessPointCertificateReplacesTruststoreEntryOnDiscovery() throws Exception {
        final String recipientCachedBeforeRenewal = "0208:17743";
        final String recipientDiscoveredAfterRenewal = "0208:17744";
        final String recipientWithOutdatedSmpRecord = "0208:17745";
        final String localAccessPointName = "blue_gw";
        final String localTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-a";
        final String otherTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-b";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", localTenantEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();
            final Party localAccessPoint = multiDomainPModeProvider.getGatewayParty();
            final long localAccessPointId = localAccessPoint.getEntityId();
            final List<Map<String, Object>> partyRowsBefore = readPartyRows("test_domain1", localAccessPointName);

            // The keystore already holds the renewed key pair; the truststore still holds the previous certificate.
            final X509Certificate renewedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, localAccessPointName);
            assertNotNull(renewedCertificate);
            final X509Certificate previousCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774100),
                    "CN=" + localAccessPointName + ",OU=Domibus,O=eDelivery,C=EU");
            assertNotEquals(renewedCertificate, previousCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, previousCertificate, localAccessPointName, true);
            assertEquals(previousCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName));

            // Before SMP is updated, a lookup with the previous certificate is cached on this node.
            publishFinalRecipient(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, previousCertificate);
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(1, getLookupCounter(recipientCachedBeforeRenewal));
            assertEquals(previousCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "A lookup with the previous certificate must not change the truststore");

            // SMP now publishes the renewed certificate. The next fresh discovery replaces the truststore entry.
            // Publishing again resets the lookup counter of the cached final recipient to zero.
            publishFinalRecipient(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, renewedCertificate);
            publishFinalRecipient(recipientDiscoveredAfterRenewal, localAccessPointName, otherTenantEndpoint, renewedCertificate);
            assertFinalRecipientIsSentToPublishedUrl(recipientDiscoveredAfterRenewal, localAccessPointName, localTenantEndpoint, otherTenantEndpoint);
            assertEquals(renewedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "Discovery must replace the entry with the certificate of the active local key pair");

            // The lookup cached before the renewal still carries the previous certificate. It must not restore that
            // certificate; the lookup is repeated in SMP and the send succeeds with the renewed certificate.
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(1, getLookupCounter(recipientCachedBeforeRenewal), "The stale cached lookup must be repeated in SMP");
            assertEquals(renewedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "A stale cached lookup must not restore the previous certificate");

            // An SMP record that still publishes the previous certificate is rejected and changes nothing.
            publishFinalRecipient(recipientWithOutdatedSmpRecord, localAccessPointName, otherTenantEndpoint, previousCertificate);
            final UserMessage outdatedMessage = buildUserMessage(recipientWithOutdatedSmpRecord);
            outdatedMessage.setMessageId("outdated-smp-record-" + UUID.randomUUID() + "@domibus.eu");
            final EbMS3Exception rejection = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(outdatedMessage, MSHRole.SENDING,
                            ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            LOG.info("Expected rejection of an SMP record that still publishes the previous certificate", rejection);
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, rejection.getEbMS3ErrorCode());
            assertEquals(outdatedMessage.getMessageId(), rejection.getRefToMessageId());
            assertTrue(rejection.getMessage().contains("certificate differs or is missing"));
            assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(recipientWithOutdatedSmpRecord));
            assertEquals(renewedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "An outdated SMP record must not restore the previous certificate");

            // The renewal changes only the truststore entry; the static gateway party is preserved.
            assertStaticParty(localAccessPointId, localAccessPointName, localTenantEndpoint, List.of(localAccessPointName));
            assertEquals(partyRowsBefore, readPartyRows("test_domain1", localAccessPointName));
        } finally {
            unpublishFinalRecipients(List.of(recipientCachedBeforeRenewal, recipientDiscoveredAfterRenewal, recipientWithOutdatedSmpRecord));
        }
    }

    /**
     * EDELIVERY-17741: the renewal must also be picked up when only a final recipient cached before the renewal
     * is sent to. The cached lookup and the truststore then both hold the previous certificate, so they agree
     * with each other, while the keystore already holds the renewed key pair. Comparing the truststore entry
     * with the certificate of the active local key pair repeats the lookup in SMP. While SMP still publishes the
     * previous certificate the message is accepted and the truststore is unchanged; once SMP publishes the
     * renewed certificate the truststore entry is replaced, and the cached lookup is reused afterwards.
     * The renewal is represented by a truststore entry that differs from the local key pair certificate.
     * Only the remote SMP lookup is replaced; no AS4 message is transmitted.
     */
    @Test
    public void renewedSharedLocalAccessPointCertificateIsPickedUpByRecipientCachedBeforeRenewal() throws Exception {
        final String recipientCachedBeforeRenewal = "0208:17746";
        final String localAccessPointName = "blue_gw";
        final String localTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-a";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", localTenantEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();

            // The keystore already holds the renewed key pair; the truststore still holds the previous certificate.
            final X509Certificate renewedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, localAccessPointName);
            assertNotNull(renewedCertificate);
            final X509Certificate previousCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1774103),
                    "CN=" + localAccessPointName + ",OU=Domibus,O=eDelivery,C=EU");
            assertNotEquals(renewedCertificate, previousCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, previousCertificate, localAccessPointName, true);

            // SMP still publishes the previous certificate; the first send caches that lookup on this node.
            publishFinalRecipient(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, previousCertificate);
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(1, getLookupCounter(recipientCachedBeforeRenewal));

            // The cached lookup equals the truststore entry, but the entry is not the local key pair certificate:
            // the lookup is repeated. SMP has not been updated yet, so the message is accepted and nothing is replaced.
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(2, getLookupCounter(recipientCachedBeforeRenewal),
                    "A truststore entry that is not the local key pair certificate must repeat the lookup in SMP");
            assertEquals(previousCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "An SMP record that still publishes the previous certificate must not change the truststore");

            // SMP now publishes the renewed certificate. Publishing again resets the lookup counter to zero.
            // The next send to the same, already cached, final recipient replaces the truststore entry.
            publishFinalRecipient(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, renewedCertificate);
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(1, getLookupCounter(recipientCachedBeforeRenewal), "The lookup cached before the renewal must be repeated in SMP");
            assertEquals(renewedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, localAccessPointName),
                    "A send to a cached final recipient must install the certificate of the active local key pair");

            // The truststore entry is now the local key pair certificate, so the cached lookup is reused.
            assertFinalRecipientIsSentToPublishedUrl(recipientCachedBeforeRenewal, localAccessPointName, localTenantEndpoint, localTenantEndpoint);
            assertEquals(1, getLookupCounter(recipientCachedBeforeRenewal), "After the replacement the cached lookup must be reused");
        } finally {
            unpublishFinalRecipients(List.of(recipientCachedBeforeRenewal));
        }
    }

    /**
     * EDELIVERY-17741: the lookup that routes a final recipient to a static party must survive the discovery
     * cleanup. It is the only record that SMP, not the static PMode URL, routes this final recipient. Without it,
     * a message sent or resent after the cleanup falls back to the static URL, which for a shared access point is
     * the sending tenant's own URL. After the cleanup, and with the in-memory URL copy cleared as on another node,
     * the message is still sent to the URL published in SMP.
     * Only the remote SMP lookup is replaced; no AS4 message is transmitted.
     */
    @Test
    public void cleanupKeepsLookupThatRoutesFinalRecipientToStaticParty() throws Exception {
        final String otherTenantRecipient = "0208:17747";
        final String localAccessPointName = "blue_gw";
        final String localTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-a";
        final String otherTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-b";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", localTenantEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();
            final X509Certificate sharedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, localAccessPointName);
            assertNotNull(sharedCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sharedCertificate, localAccessPointName, true);

            publishFinalRecipient(otherTenantRecipient, localAccessPointName, otherTenantEndpoint, sharedCertificate);
            assertFinalRecipientIsSentToPublishedUrl(otherTenantRecipient, localAccessPointName, localTenantEndpoint, otherTenantEndpoint);

            // A limit in the future makes every lookup count as not refreshed.
            final Date cleanupLimit = DateUtils.addHours(new Date(), 1);
            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(cleanupLimit, () -> false);
            dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();

            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(otherTenantRecipient);
            assertNotNull(lookup, "The cleanup must keep the lookup that routes a final recipient to a static party");
            assertEquals(localAccessPointName, lookup.getPartyName());
            assertEquals(otherTenantEndpoint, lookup.getFinalRecipientUrl());
            assertEquals(otherTenantEndpoint, pModeService.getReceiverPartyEndpoint(localAccessPointName, localTenantEndpoint, false,
                    buildUserMessage(otherTenantRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT),
                    "A message sent after the cleanup must not fall back to the static URL");
        } finally {
            unpublishFinalRecipients(List.of(otherTenantRecipient));
        }
    }

    /**
     * EDELIVERY-17741: one final recipient can publish different URLs for different document types, for example
     * when its invoices and its orders are hosted by different tenants of a shared access point. Each document
     * type keeps its own lookup, stored with a readable description of its context, so a message submitted
     * first is still sent to the URL discovered for its own
     * document type after another document type was looked up for the same final recipient. Before, the second
     * lookup replaced the only URL stored for the recipient, and the first message was sent to it.
     * The SMP replacement publishes one URL per final recipient, so the URL of the second document type is
     * published by replacing the record before that lookup. No AS4 message is transmitted.
     */
    @Test
    public void finalRecipientKeepsOneUrlPerDocumentType() throws Exception {
        final String finalRecipient = "0208:17748";
        final String localAccessPointName = "blue_gw";
        final String localTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-a";
        final String otherTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-b";
        // Neither published URL is the gateway's own URL, so a fallback to the PMode URL cannot pass for either.
        final String thirdTenantEndpoint = "http://localhost:8080/domibus/services/msh?domain=tenant-c";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        final UserMessage firstDocument = buildUserMessage(finalRecipient);
        final UserMessage secondDocument = buildUserMessageForTestService(finalRecipient);

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", localTenantEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();
            final X509Certificate sharedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, localAccessPointName);
            assertNotNull(sharedCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sharedCertificate, localAccessPointName, true);

            // The first document type is hosted by the other tenant.
            publishFinalRecipient(finalRecipient, localAccessPointName, otherTenantEndpoint, sharedCertificate);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(firstDocument, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(1, getLookupCounter(finalRecipient));

            // The second document type of the same final recipient is hosted by a third tenant.
            // It is submitted before the first message is dispatched.
            publishFinalRecipient(finalRecipient, localAccessPointName, thirdTenantEndpoint, sharedCertificate);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(secondDocument, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(1, getLookupCounter(finalRecipient), "Another document type is looked up in SMP on its own");

            assertEquals(otherTenantEndpoint, pModeService.getReceiverPartyEndpoint(localAccessPointName, localTenantEndpoint, false,
                    firstDocument, DynamicDiscoveryValueSource.FINAL_RECIPIENT),
                    "The first message must be sent to the URL discovered for its own document type");
            assertEquals(thirdTenantEndpoint, pModeService.getReceiverPartyEndpoint(localAccessPointName, localTenantEndpoint, false,
                    secondDocument, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

            // The same holds on a node that has no in-memory copy of the URLs.
            dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
            assertEquals(otherTenantEndpoint, pModeService.getReceiverPartyEndpoint(localAccessPointName, localTenantEndpoint, false,
                    firstDocument, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertEquals(thirdTenantEndpoint, pModeService.getReceiverPartyEndpoint(localAccessPointName, localTenantEndpoint, false,
                    secondDocument, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

            // Each document type has its own lookup, stored with a readable description of its context.
            final List<DynamicDiscoveryLookupEntity> lookups = dynamicDiscoveryLookupDao.findAll();
            assertEquals(2, lookups.size(), "One lookup per document type of the final recipient");
            final Map<String, String> urlByLookupContext = new HashMap<>();
            for (DynamicDiscoveryLookupEntity lookup : lookups) {
                assertEquals(finalRecipient, lookup.getFinalRecipientValue());
                assertEquals(localAccessPointName, lookup.getPartyName());
                assertEquals(64, lookup.getLookupKey().length(), "The key is the SHA-256 digest of the lookup context");
                urlByLookupContext.put(lookup.getLookupContext(), lookup.getFinalRecipientUrl());
            }
            assertEquals(otherTenantEndpoint, urlByLookupContext.get(
                    "FINAL_RECIPIENT | default | 0208:17748 | - | TC1Leg1 | bdx:noprocess | tc1"));
            assertEquals(thirdTenantEndpoint, urlByLookupContext.get(
                    "FINAL_RECIPIENT | default | 0208:17748 | - | http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/test"
                            + " | http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/service | -"));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            for (UserMessage document : List.of(firstDocument, secondDocument)) {
                final String lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(document, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey);
            }
            domainContextProvider.setCurrentDomain(DOMAIN);
            deleteAllFinalRecipients();
        }
    }

    /**
     * Builds a message for the final recipient that uses the test service and action of the discovery PMode,
     * a second document type handled by the same process as {@link #buildUserMessage(String)}.
     */
    private UserMessage buildUserMessageForTestService(String finalRecipient) {
        final UserMessage userMessage = buildUserMessage(finalRecipient);
        final ServiceEntity testService = new ServiceEntity();
        testService.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/service");
        userMessage.setService(testService);
        final ActionEntity testAction = new ActionEntity();
        testAction.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/test");
        userMessage.setAction(testAction);
        return userMessage;
    }

    /** Publishes a final recipient in the SMP replacement with the given access point URL and certificate, and resets its lookup counter. */
    private void publishFinalRecipient(String finalRecipient, String accessPointPartyName, String accessPointUrl, X509Certificate certificate) {
        final SMPEndpoint smpEndpoint = DynamicDiscoveryFactoryTest.buildEndpoint(PROCESS_IDENTIFIER, TRANSPORT_PROFILE, accessPointUrl, certificate);
        participantConfigurations.put(finalRecipient, new FinalRecipientConfiguration(certificate, smpEndpoint, accessPointPartyName));
        resetLookupCounter(finalRecipient);
    }

    /**
     * Resolves a FINAL_RECIPIENT send and verifies that the receiver is the static local gateway party and that the
     * message is sent to the URL published for the final recipient, not to the local gateway URL.
     */
    private void assertFinalRecipientIsSentToPublishedUrl(String finalRecipient, String localAccessPointName,
                                                          String localAccessPointEndpoint, String publishedUrl) throws EbMS3Exception {
        final UserMessage message = buildUserMessage(finalRecipient);
        final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(message,
                MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
        assertEquals(localAccessPointName, exchange.getReceiverParty());
        assertEquals(localAccessPointName, message.getPartyInfo().getToParty());
        final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
        assertNotNull(lookup);
        assertEquals(localAccessPointName, lookup.getPartyName());
        assertEquals(publishedUrl, lookup.getFinalRecipientUrl());
        assertEquals(publishedUrl, pModeService.getReceiverPartyEndpoint(localAccessPointName, localAccessPointEndpoint, false,
                buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
    }

    /** Removes the final recipients from the SMP replacement, the endpoint cache and the lookup table of the default domain. */
    private void unpublishFinalRecipients(List<String> finalRecipients) {
        domainContextProvider.setCurrentDomain(DOMAIN);
        for (String finalRecipient : finalRecipients) {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            final String lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                    buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey);
        }
        deleteAllFinalRecipients();
    }

    /**
     * EDELIVERY-17392: a renamed static party must remain the only party with its PartyId/type
     * when dynamic discovery derives its PartyId from the certificate CN.
     * The lookup must reference its internal name, while To retains the discovered identity.
     */
    @Test
    public void lookupFinalRecipientWithRenamedStaticPartyDoesNotDuplicateItsIdentifier() throws Exception {
        final Domain red = new Domain("red", "red");
        final String finalRecipient = "0208:17336";
        final String staticPartyName = "blue_static_gw";
        final String certificateCn = "blue_gw";
        final String senderIdentifier = "domibus-blue";
        final String staticEndpoint = "http://localhost:8080/domibus/services/msh?domain=default";
        final String discoveredEndpoint = staticEndpoint;
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN, red));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        originalRedKeystore = multiDomainCertificateProvider.getKeyStoreContent(red);
        originalRedKeystore.setFileName("gateway_keystore.p12");
        final KeyStoreContentInfo sharedKeystore = multiDomainCertificateProvider.getKeyStoreContent(DOMAIN);
        sharedKeystore.setFileName("gateway_keystore.p12");
        originalRedPrivateKeyAlias = domibusPropertyProvider.getProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);

        try {
            domainContextProvider.setCurrentDomain(red);
            domibusPropertyProvider.setProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, certificateCn);
            multiDomainCertificateProvider.replaceKeyStore(red, sharedKeystore);
            redKeystoreReplaced = true;
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("http://localhost:8080/domibus/services/msh", discoveredEndpoint,
                            "</initiatorParties>", "</initiatorParties><responderParties><responderParty name=\"blue_gw\"/></responderParties>"));

            domainContextProvider.setCurrentDomain(DOMAIN);
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("party=\"blue_gw\"", "party=\"" + staticPartyName + "\"",
                            "<party name=\"blue_gw\"", "<party name=\"" + staticPartyName + "\"",
                            "<initiatorParty name=\"blue_gw\"/>", "<initiatorParty name=\"" + staticPartyName + "\"/>",
                            "<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>",
                            "<identifier partyId=\"blue_gw\" partyIdType=\"partyTypeUrn\"/>"
                                    + "<identifier partyId=\"domibus-blue\" partyIdType=\"partyTypeUrn\"/>",
                            "http://localhost:8080/domibus/services/msh", staticEndpoint));
            deleteAllFinalRecipients();
            refreshPmode();

            final Party staticParty = multiDomainPModeProvider.getGatewayParty();
            final long staticPartyId = staticParty.getEntityId();
            final List<Map<String, Object>> staticPartyRows = readPartyRows("test_domain1", staticPartyName);
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertOnlyStaticPartyHasIdentifier("test_domain1", certificateCn, staticPartyName);

            final X509Certificate sharedCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, certificateCn);
            assertNotNull(sharedCertificate);
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromKeystore(red, certificateCn));
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(null);
            assertNotNull(configuration);
            assertTrue(configuration.isLegacyConfiguration(), "This fixture isolates internal-name persistence in legacy mode");
            final String staticCertificateAlias = securityProfileService.getCertificateAliasForPurpose(
                    staticPartyName, configuration, CertificatePurpose.SIGN);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sharedCertificate, staticCertificateAlias, true);
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticCertificateAlias));
            participantConfigurations.put(finalRecipient, new FinalRecipientConfiguration(sharedCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpoint(PROCESS_IDENTIFIER, TRANSPORT_PROFILE,
                            discoveredEndpoint, sharedCertificate), certificateCn));
            resetLookupCounter(finalRecipient);

            final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            final UserMessage lookupMessage = buildUserMessage(finalRecipient);
            final String lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                    lookupMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            provider.lookupAndUpdateConfigurationForToPartyId(lookupCacheKey, lookupMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertEquals(1, getLookupCounter(finalRecipient));
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup);
            assertEquals(staticPartyName, lookup.getPartyName(),
                    "DDC lookup cleanup uses the resolved internal PMode name, not the discovered PartyId/CN");
            assertEquals(certificateCn, lookupMessage.getPartyInfo().getTo().getToPartyId().getValue());
            assertEquals(AP_PARTY_ID_TYPE, lookupMessage.getPartyInfo().getTo().getToPartyId().getType());
            assertEquals(discoveredEndpoint, lookup.getFinalRecipientUrl());
            assertEquals(discoveredEndpoint, pModeService.getReceiverPartyEndpoint(staticPartyName, staticEndpoint, false,
                    buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertEquals(staticPartyRows, readPartyRows("test_domain1", staticPartyName));
            assertOnlyStaticPartyHasIdentifier("test_domain1", certificateCn, staticPartyName);

            final UserMessage cachedMessage = buildUserMessage(finalRecipient);
            final DynamicDiscoveryCheckResult cachedResult = provider.checkIfDynamicDiscoveryShouldBePerformed(
                    cachedMessage, provider.findDynamicCandidateProcesses(cachedMessage, ProcessingType.PUSH, MSHRole.SENDING),
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertNotNull(cachedResult.getEndpointInfo(), "This assertion must exercise an actual endpoint cache hit");
            assertFalse(cachedResult.isPerformDynamicDiscovery(),
                    "A cached receiving identity must resolve its static party despite a different internal name");
            assertEquals(staticPartyName, cachedResult.getPmodeReceiverParty().getName());
            final MessageExchangeConfiguration cachedExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    cachedMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertEquals(staticPartyName, cachedExchange.getReceiverParty());
            assertEquals(certificateCn, cachedMessage.getPartyInfo().getTo().getToPartyId().getValue(),
                    "Cache reuse must retain the discovered PartyId, not substitute the internal static name");
            assertEquals(AP_PARTY_ID_TYPE, cachedMessage.getPartyInfo().getTo().getToPartyId().getType());
            assertEquals(1, getLookupCounter(finalRecipient), "Cache reuse must not repeat the SMP call");

            refreshPmode();
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertOnlyStaticPartyHasIdentifier("test_domain1", certificateCn, staticPartyName);
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticCertificateAlias));

            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(
                    DateUtils.addHours(new Date(), 1), () -> false);
            // The lookup that routes this final recipient to the static party is kept by the cleanup.
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient));
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertEquals(staticPartyRows, readPartyRows("test_domain1", staticPartyName));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, certificateCn),
                    "A CN in a static-party lookup does not establish dynamic ownership of a local-key alias");
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticCertificateAlias),
                    "Cleanup must preserve the certificate required by the resolved static party");

            refreshPmode();
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertOnlyStaticPartyHasIdentifier("test_domain1", certificateCn, staticPartyName);

            // Retry discovery after cleanup and reload. The SMP endpoint cache is still valid, so the remote lookup
            // is not repeated; the cached endpoint must recreate the DDC row with the internal name
            // without duplicating the static identity or replacing its required certificate.
            provider.lookupAndUpdateConfigurationForToPartyId(lookupCacheKey, buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertEquals(1, getLookupCounter(finalRecipient));
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient));
            assertEquals(staticPartyName, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getPartyName());
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(certificateCn, senderIdentifier));
            assertEquals(staticPartyRows, readPartyRows("test_domain1", staticPartyName));
            assertEquals(sharedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticCertificateAlias));
            assertOnlyStaticPartyHasIdentifier("test_domain1", certificateCn, staticPartyName);
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            deleteAllFinalRecipients();
        }
    }

    @ParameterizedTest
    @CsvSource(value = {
            "domibus-red|urn:fdc:peppol.eu:2017:identifiers:ap|true",
            "DOMIBUS-RED|URN:FDC:PEPPOL.EU:2017:IDENTIFIERS:AP|true",
            "red-secondary|urn:fdc:peppol.eu:2017:identifiers:ap|true",
            "domibus-red|urn:example:wrong-type|false",
            "domibus-red|<null>|false",
            "red_internal|urn:fdc:peppol.eu:2017:identifiers:ap|false",
            "urn:example:untyped-red|<null>|true",
            "urn:example:untyped-red|''|true"
    }, delimiter = '|', nullValues = "<null>")
    public void partyIdentityResolutionPreservesIdentifierAndTypeSemantics(String identifier, String type, boolean matches) throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                Map.of("</parties>", """
                        <party name="red_internal" endpoint="http://red.example.test/msh" allowChunking="false">
                            <identifier partyId="domibus-red" partyIdType="partyTypeUrn"/>
                            <identifier partyId="red-secondary" partyIdType="partyTypeUrn"/>
                            <identifier partyId="urn:example:untyped-red"/>
                        </party></parties>
                        """));

        if (matches) {
            assertEquals("red_internal", multiDomainPModeProvider.findPartyName(identifier, type));
        } else {
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findPartyName(identifier, type));
            LOG.info("Identity [{}] with type [{}] correctly rejected without a name or value-only fallback", identifier, type, error);
            assertEquals(ErrorCode.EBMS_0003, error.getErrorCodeObject());
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void staticPartyToResolutionPreservesProcessRestrictionsWithoutSmp(boolean restrictiveProcess) throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final Map<String, String> replacements = new HashMap<>();
        replacements.put("</parties>", """
                <party name="red_internal" endpoint="http://red.example.test/msh" allowChunking="false">
                    <identifier partyId="domibus-red" partyIdType="partyTypeUrn"/>
                </party></parties>
                """);
        if (restrictiveProcess) {
            replacements.put("</initiatorParties>", """
                    </initiatorParties>
                    <responderParties><responderParty name="blue_gw"/></responderParties>
                    """);
        }
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION, replacements);
        final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
        final Party receiver = multiDomainPModeProvider.getPartyByName("red_internal");
        final List<Map<String, Object>> rowsBefore = readPartyRows("test_domain1", "red_internal");
        final Map<String, List<String>> associationsBefore = captureProcessPartyAssociations();
        final List<StoreEntry> certificatesBefore = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
        final String profileBefore = receiver.getSecurityProfile();
        final String userNameBefore = receiver.getUserName();
        final String passwordBefore = receiver.getPassword();
        assertTrue(multiDomainPModeProvider.findAllProcesses().stream()
                .flatMap(process -> process.getResponderParties().stream())
                .noneMatch(party -> party.getName().equals("red_internal")));
        final UserMessage message = buildStaticUserMessage(null, "blue_gw", "domibus-red");
        if (restrictiveProcess) {
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.SENDING,
                            ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            LOG.info("Known static receiver correctly rejected by the restrictive process without SMP lookup", error);
        } else {
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals("red_internal", exchange.getReceiverParty());
            assertEquals(receiver.getEndpoint(), pModeService.getReceiverPartyEndpoint(receiver.getName(),
                    receiver.getEndpoint(), receiver.isDynamic(), message, DynamicDiscoveryValueSource.PARTY_TO));
        }
        assertEquals(countersBefore, lookupCounter, "Known static PARTY_TO must not trigger any SMP lookup");
        assertStaticParty(receiver.getEntityId(), "red_internal", "http://red.example.test/msh", List.of("domibus-red"));
        assertEquals(rowsBefore, readPartyRows("test_domain1", "red_internal"));
        assertEquals("domibus-red", message.getPartyInfo().getTo().getToPartyId().getValue());
        assertEquals(AP_PARTY_ID_TYPE, message.getPartyInfo().getTo().getToPartyId().getType());
        assertEquals(associationsBefore, captureProcessPartyAssociations(),
                "Accepted or rejected static PARTY_TO PUSH must retain all initiator/responder associations");
        assertEquals(certificatesBefore, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
        final Party receiverAfter = multiDomainPModeProvider.getPartyByName("red_internal");
        assertEquals(profileBefore, receiverAfter.getSecurityProfile());
        assertEquals(userNameBefore, receiverAfter.getUserName());
        assertEquals(passwordBefore, receiverAfter.getPassword());
    }

    /** Captures party names, not mutable party lists, to detect association changes after resolution. */
    private Map<String, List<String>> captureProcessPartyAssociations() {
        final Map<String, List<String>> associations = new TreeMap<>();
        for (Process process : multiDomainPModeProvider.findAllProcesses()) {
            associations.put(process.getName() + "/initiators",
                    process.getInitiatorParties().stream().map(Party::getName).sorted().toList());
            associations.put(process.getName() + "/responders",
                    process.getResponderParties().stream().map(Party::getName).sorted().toList());
        }
        return associations;
    }

    @Test
    public void incomingDynamicNameCollisionPreservesExistingIdentity() throws Exception {
        final String senderId = "yellow_step5";
        final String senderName = dynamicPartyNameGenerator.generatePartyName(senderId, AP_PARTY_ID_TYPE);
        final String otherType = "urn:example:other-ap-type";
        final String otherSenderName = dynamicPartyNameGenerator.generatePartyName(senderId, otherType);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                Map.of("<initiatorParties>", "<responderParties>",
                        "</initiatorParties>", "</responderParties>",
                        "<initiatorParty name=\"blue_gw\"/>", "<responderParty name=\"blue_gw\"/>"));
        final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
        try {
            final UserMessage firstMessage = buildStaticUserMessage(null, senderId, "blue_gw");
            final MessageExchangeConfiguration firstExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    firstMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(senderName, firstExchange.getSenderParty());
            final Party sender = multiDomainPModeProvider.getPartyByName(senderName);
            assertTrue(sender.isDynamic());
            final List<Map<String, Object>> rowsBefore = readPartyRows("test_domain1", senderName);
            assertEquals(1, rowsBefore.size(), "Receiving must persist the dynamic identity through the normal service flow");

            final UserMessage conflictingMessage = buildStaticUserMessage(null, senderId, "blue_gw");
            conflictingMessage.setMessageId("incoming-name-collision-step5@domibus.eu");
            conflictingMessage.getPartyInfo().getFrom().getFromPartyId().setType(otherType);
            final MessageExchangeConfiguration secondExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    conflictingMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(otherSenderName, secondExchange.getSenderParty());
            assertNotEquals(senderName, otherSenderName);
            assertEquals(senderId, conflictingMessage.getPartyInfo().getFrom().getFromPartyId().getValue());
            final Party otherSender = multiDomainPModeProvider.getPartyByName(otherSenderName);
            assertEquals(otherType, otherSender.getIdentifiers().getFirst().getPartyIdType().getValue());
            assertEquals(rowsBefore, readPartyRows("test_domain1", senderName));
            final Party preservedSender = multiDomainPModeProvider.getPartyByName(senderName);
            assertTrue(preservedSender.isDynamic());
            assertEquals(sender.getEntityId(), preservedSender.getEntityId());
            assertEquals(senderId, preservedSender.getIdentifiers().getFirst().getPartyId());
            assertEquals(AP_PARTY_ID_TYPE, preservedSender.getIdentifiers().getFirst().getPartyIdType().getValue());
            assertEquals(countersBefore, lookupCounter, "Neither receiving request may perform an SMP lookup");
            assertEquals(senderName, multiDomainPModeProvider.findUserMessageExchangeContext(
                    buildStaticUserMessage(null, senderId, "blue_gw"), MSHRole.RECEIVING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO).getSenderParty());
        } finally {
            multiDomainPModeProvider.removePartiesAndPersist(List.of(senderName, otherSenderName));
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void incomingGeneratedNameRejectsPersistedStaticOwner(boolean staleLocalPmode) throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final String senderIdentifier = "persisted-name-owner-step12";
        final String generatedName = dynamicPartyNameGenerator.generatePartyName(senderIdentifier, AP_PARTY_ID_TYPE);
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                Map.of("<initiatorParties>", "<responderParties>",
                        "</initiatorParties>", "</responderParties>",
                        "<initiatorParty name=\"blue_gw\"/>", "<responderParty name=\"blue_gw\"/>",
                        "</parties>", "<party name=\"" + generatedName + "\" endpoint=\"http://static.example.test/msh\">"
                                + "<identifier partyId=\"persisted-static-owner\" partyIdType=\"partyTypeUrn\"/></party></parties>"));
        final Party staticOwner = multiDomainPModeProvider.getPartyByName(generatedName);
        assertNotNull(staticOwner);
        assertFalse(staticOwner.isDynamic());
        final List<Map<String, Object>> rowsBefore = readPartyRows("test_domain1", generatedName);
        assertEquals(1, rowsBefore.size());
        final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
        final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        final Configuration configuration = provider.getConfiguration();
        if (staleLocalPmode) {
            // Model a node whose local party list has not yet received the persisted configuration.
            // The database fixture is created by the real PMode upload, not by direct DAO inserts.
            configuration.getBusinessProcesses().removeParty(staticOwner);
            assertNull(multiDomainPModeProvider.getPartyByName(generatedName));
            assertEquals(rowsBefore, readPartyRows("test_domain1", generatedName));
        }
        final UserMessage message = buildStaticUserMessage(null, senderIdentifier, "blue_gw");
        message.setMessageId("persisted-name-owner-" + staleLocalPmode + "@domibus.eu");
        try {
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.RECEIVING,
                            ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            LOG.info("Incoming generated-name collision rejected; stale local PMode [{}]", staleLocalPmode, error);
            assertEquals(ErrorCode.EBMS_0003, error.getErrorCodeObject());
            assertEquals(message.getMessageId(), error.getRefToMessageId());
            assertTrue(error.getMessage().contains(generatedName));
            assertEquals(rowsBefore, readPartyRows("test_domain1", generatedName));
            assertNull(dynamicPartyDao.findDynamicParty(generatedName));
            for (Party party : provider.findAllParties()) {
                for (Identifier identifier : party.getIdentifiers()) {
                    assertNotEquals(senderIdentifier, identifier.getPartyId(), "Rejected sender must not be registered locally");
                }
            }
            assertEquals(countersBefore, lookupCounter, "Receiving must not perform an SMP lookup");
        } finally {
            // Discard any incorrectly registered local party without deleting the persisted static party.
            final Party localOwner = multiDomainPModeProvider.getPartyByName(generatedName);
            if (localOwner != null && localOwner != staticOwner) {
                configuration.getBusinessProcesses().removeParty(localOwner);
                for (Process process : configuration.getBusinessProcesses().getProcesses()) {
                    process.getInitiatorParties().remove(localOwner);
                    process.getResponderParties().remove(localOwner);
                }
            }
            if (!configuration.getBusinessProcesses().getParties().contains(staticOwner)) {
                configuration.getBusinessProcesses().addParty(staticOwner);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    public void incomingGeneratedNameChecksPersistedDynamicIdentity(boolean sameIdentity) throws Exception {
        capturePartyToLookupTestState();
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final String senderIdentifier = "persisted-dynamic-step12";
        final String generatedName = dynamicPartyNameGenerator.generatePartyName(senderIdentifier, AP_PARTY_ID_TYPE);
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("<initiatorParties>", "<responderParties>", "</initiatorParties>", "</responderParties>",
                            "<initiatorParty name=\"blue_gw\"/>", "<responderParty name=\"blue_gw\"/>"));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            final Party originalParty = provider.createOrUpdateParty(senderIdentifier, AP_PARTY_ID_TYPE, "https://persisted.example.test/msh", "rsa");
            originalParty.setUserName("persisted-user");
            originalParty.setPassword("persisted-test-password");
            if (!sameIdentity) {
                originalParty.getIdentifiers().getFirst().setPartyId("different-persisted-identity");
            }
            provider.updateInitiatorPartiesInPmode(provider.findAllProcesses(), originalParty);
            provider.persistAndSignal(originalParty);
            final List<Map<String, Object>> rowsBefore = readPartyRows("test_domain1", generatedName);
            final SecurityProfileConfiguration profile = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            final String signAlias = securityProfileService.getCertificateAliasForPurpose(generatedName, profile, CertificatePurpose.SIGN);
            final String encryptAlias = securityProfileService.getCertificateAliasForPurpose(generatedName, profile, CertificatePurpose.ENCRYPT);
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signingCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Signature");
            final X509Certificate encryptionCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            assertNotNull(signingCertificate);
            assertNotNull(encryptionCertificate);
            assertNotEquals(signingCertificate, encryptionCertificate);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, signingCertificate, signAlias, true);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, encryptionCertificate, encryptAlias, true);

            provider.removeParties(List.of(generatedName)); // Simulate a node that has not received the registration signal.
            assertNull(provider.getPartyByName(generatedName));
            assertEquals(rowsBefore, readPartyRows("test_domain1", generatedName));
            final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
            final UserMessage message = buildStaticUserMessage(null, senderIdentifier, "blue_gw");
            if (sameIdentity) {
                final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                        message, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
                assertEquals(generatedName, exchange.getSenderParty());
                final Party restored = provider.getPartyByName(generatedName);
                assertEquals("rsa", restored.getSecurityProfile());
                assertEquals(originalParty.getEndpoint(), restored.getEndpoint());
                assertEquals(originalParty.getUserName(), restored.getUserName());
                assertEquals(originalParty.getPassword(), restored.getPassword());
                assertTrue(provider.findAllProcesses().stream().allMatch(process -> process.getInitiatorParties().contains(restored)));
            } else {
                final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                        () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.RECEIVING,
                                ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
                LOG.info("Persisted dynamic name owner with a different identity correctly rejected", error);
                assertEquals(ErrorCode.EBMS_0003, error.getErrorCodeObject());
                assertEquals(message.getMessageId(), error.getRefToMessageId());
                assertNull(provider.getPartyByName(generatedName));
            }
            assertEquals(rowsBefore, readPartyRows("test_domain1", generatedName));
            assertEquals(signingCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias));
            assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias));
            assertEquals(countersBefore, lookupCounter, "Incoming restoration must not perform SMP lookup");
        } finally {
            multiDomainPModeProvider.removePartiesAndPersist(List.of(generatedName));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
        }
    }

    @Test
    public void incomingUnknownSenderIsRejectedByRestrictiveProcessWithoutSmp() throws Exception {
        final String senderId = "unknown_step5";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                Map.of("</parties>", """
                                <party name="red_internal" endpoint="http://red.example.test/msh" allowChunking="false">
                                    <identifier partyId="domibus-red" partyIdType="partyTypeUrn"/>
                                </party></parties>
                                """,
                        "<initiatorParty name=\"blue_gw\"/>", "<initiatorParty name=\"red_internal\"/>",
                        "</initiatorParties>", "</initiatorParties><responderParties><responderParty name=\"blue_gw\"/></responderParties>"));
        final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
        final List<Map<String, Object>> staticRowsBefore = readPartyRows("test_domain1", "red_internal");
        final UserMessage message = buildStaticUserMessage(null, senderId, "blue_gw");
        final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.RECEIVING,
                        ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
        LOG.info("Unknown incoming sender rejected by the static initiator restriction without SMP or party registration", error);
        assertEquals(ErrorCode.EBMS_0010, error.getErrorCodeObject());
        assertEquals("No matching dynamic discovery processes found for message.", error.getMessage());
        assertNull(multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(senderId)));
        assertTrue(readPartyRows("test_domain1", expectedDynamicPartyName(senderId)).isEmpty());
        assertEquals(staticRowsBefore, readPartyRows("test_domain1", "red_internal"));
        assertEquals(countersBefore, lookupCounter);
        assertEquals("red_internal", multiDomainPModeProvider.findUserMessageExchangeContext(
                buildStaticUserMessage(null, "domibus-red", "blue_gw"), MSHRole.RECEIVING,
                ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO).getSenderParty());
    }

    @Test
    public void pmodeUploadRejectsDuplicatePartyIdWithDifferentTypes() throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final PModeArchiveInfo activePmode = pModeService.getCurrentPMode();
        final byte[] originalPmode = pModeService.getPModeFile(activePmode.getId());
        final List<Map<String, Object>> rowsBefore = readPartyRows("test_domain1", "blue_gw");
        final String duplicatePmode = new String(originalPmode, StandardCharsets.UTF_8)
                .replace("</partyIdTypes>", "<partyIdType name=\"otherType\" value=\"urn:example:other-ap-type\"/></partyIdTypes>")
                .replace("</parties>", """
                        <party name="different_internal_name" endpoint="http://red.example.test/msh" allowChunking="false">
                            <identifier partyId="blue_gw" partyIdType="otherType"/>
                        </party></parties>
                        """);
        final PModeValidationException error = assertThrows(PModeValidationException.class,
                () -> pModeService.updatePModeFile(duplicatePmode.getBytes(StandardCharsets.UTF_8), "Reject duplicate identifier with different type"));
        LOG.info("PMode upload correctly rejects a duplicate PartyId value even when its type differs", error);
        assertTrue(error.getIssues().stream().anyMatch(issue ->
                issue.getMessage().equals("Duplicate party identifier [blue_gw] found.")),
                "The rejection must identify the duplicated PartyId, not an unrelated validation failure");
        assertEquals(activePmode.getId(), pModeService.getCurrentPMode().getId());
        assertArrayEquals(originalPmode, pModeService.getPModeFile(activePmode.getId()));
        assertEquals(rowsBefore, readPartyRows("test_domain1", "blue_gw"));
        assertNull(multiDomainPModeProvider.getPartyByName("different_internal_name"));
    }

    /**
     * A discovered CN can equal another party's profile/purpose alias. Exercise the real
     * lookup listener, database and truststore cleanup without an AS4 exchange.
     */
    @ParameterizedTest
    @CsvSource({"rsa,SIGN,false", "rsa,ENCRYPT,false", "rsa_bst,SIGN,false", "rsa_bst,ENCRYPT,false",
            "rsa,SIGN,true", "rsa,ENCRYPT,true", "rsa_bst,SIGN,true", "rsa_bst,ENCRYPT,true"})
    public void cleanupPreservesStaticSecurityProfileAliases(String profileCode, String purposeName,
                                                             boolean manualRemoval) throws Exception {
        final Domain red = new Domain("red", "red");
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN, red));
        originalRedPrivateKeyAlias = domibusPropertyProvider.getProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        final String originalProfilesActive = domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final String rsaBstEnabledProperty = "domibus.security.profile.rsa_bst.enabled";
        final String originalRsaBstEnabled = domibusPropertyProvider.getProperty(DOMAIN, rsaBstEnabledProperty);
        final String protectedRecipient = "cleanup-static-" + UUID.randomUUID();
        final String unrelatedRecipient = "cleanup-unrelated-" + UUID.randomUUID();

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            // Follow the security-profile IT setup: enable profiles before activating them.
            domibusPropertyProvider.setBooleanProperty(DOMAIN, rsaBstEnabledProperty, true);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfiguration(profileCode);
            assertNotNull(configuration);
            assertFalse(configuration.isLegacyConfiguration());
            final Party staticParty = multiDomainPModeProvider.getGatewayParty();
            assertFalse(staticParty.isDynamic());
            final CertificatePurpose purpose = CertificatePurpose.valueOf(purposeName);
            final String protectedAlias = securityProfileService.getCertificateAliasForPurpose(staticParty.getName(), configuration, purpose);
            final String unrelatedAlias = securityProfileService.getCertificateAliasForPurpose("cleanup_unrelated", configuration, purpose);
            assertEquals(staticParty.getName() + "_" + profileCode + "_" + purposeName.toLowerCase(Locale.ROOT), protectedAlias);

            final X509Certificate protectedCertificate = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1739201), "CN=" + protectedAlias + ",OU=Domibus,O=eDelivery,C=EU");
            final X509Certificate unrelatedCertificate = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1739202), "CN=" + unrelatedAlias + ",OU=Domibus,O=eDelivery,C=EU");
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, protectedCertificate, protectedAlias, true);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, unrelatedCertificate, unrelatedAlias, true);
            // Legacy dynamic names can coincide with another party's profile/purpose alias.
            // Register the dynamic parties; lookup rows without corresponding parties do not authorize certificate deletion.
            final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            for (String legacyPartyName : List.of(protectedAlias, unrelatedAlias)) {
                final Party legacyParty = provider.createOrUpdateParty(legacyPartyName, AP_PARTY_ID_TYPE, staticParty.getEndpoint(), null);
                // Preserve this historical fixture's name-equals-identifier convention; do not rename existing dynamic parties.
                legacyParty.setName(legacyPartyName);
                provider.persistAndSignal(legacyParty);
            }
            dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(protectedRecipient, staticParty.getEndpoint(),
                    protectedAlias, AP_PARTY_ID_TYPE, List.of(), protectedAlias, protectedCertificate,
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);
            dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(unrelatedRecipient, staticParty.getEndpoint(),
                    unrelatedAlias, AP_PARTY_ID_TYPE, List.of(), unrelatedAlias, unrelatedCertificate,
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(protectedRecipient));
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(unrelatedRecipient));

            if (manualRemoval) {
                final List<eu.domibus.api.party.Party> parties = partyService.getParties(null, null, null, null, null, 0, 1000);
                assertTrue(parties.removeIf(party -> protectedAlias.equals(party.getName())));
                assertTrue(parties.removeIf(party -> unrelatedAlias.equals(party.getName())));
                partyService.updateParties(parties, new HashMap<>());
                assertNull(dynamicPartyDao.findDynamicParty(protectedAlias));
                assertNull(dynamicPartyDao.findDynamicParty(unrelatedAlias));
            } else {
                dynamicDiscoveryCertificateCleanupService.deleteFromTruststoreExpiredDdcCertificates(DateUtils.addHours(new Date(), 1));
            }

            assertEquals(protectedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, protectedAlias),
                    "Cleanup must preserve a static party's profile/purpose alias");
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, unrelatedAlias),
                    "A profile/purpose suffix alone must not protect an unrelated alias");
        } finally {
            try {
                for (String finalRecipient : List.of(protectedRecipient, unrelatedRecipient)) {
                    final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
                    if (lookup != null) {
                        dynamicDiscoveryLookupDao.deleteAll(List.of(lookup));
                    }
                }
                dynamicDiscoveryLookupService.deleteFinalRecipientsFromCache(List.of(protectedRecipient, unrelatedRecipient));
                final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfiguration(profileCode);
                final CertificatePurpose purpose = CertificatePurpose.valueOf(purposeName);
                multiDomainPModeProvider.removePartiesAndPersist(List.of(
                        securityProfileService.getCertificateAliasForPurpose(multiDomainPModeProvider.getGatewayParty().getName(), configuration, purpose),
                        securityProfileService.getCertificateAliasForPurpose("cleanup_unrelated", configuration, purpose)));
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
                domibusPropertyProvider.setProperty(DOMAIN, rsaBstEnabledProperty, originalRsaBstEnabled);
                domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    private Map<Domain, byte[]> captureCurrentPmodes(List<Domain> domains) {
        Map<Domain, byte[]> result = new HashMap<>();
        for (Domain domain : domains) {
            domainContextProvider.setCurrentDomain(domain);
            PModeArchiveInfo currentPmode = pModeService.getCurrentPMode();
            result.put(domain, currentPmode == null ? null : pModeService.getPModeFile(currentPmode.getId()));
        }
        domainContextProvider.setCurrentDomain(DOMAIN);
        return result;
    }

    @Test
    public void cleanupRestoresPmodeAfterTruststoreRestorationFails() throws Exception {
        final Map<Domain, byte[]> initialPmodes = captureCurrentPmodes(List.of(DOMAIN));
        originalPmodeByDomain = initialPmodes;
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final Map<Domain, byte[]> savedPmodes = captureCurrentPmodes(List.of(DOMAIN));
        final KeyStoreContentInfo savedTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        savedTruststore.setFileName("gateway_truststore.p12");
        final byte[] savedStoreBytes = savedTruststore.getContent();
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            final PModeArchiveInfo changedPmode = pModeService.getCurrentPMode();
            originalPmodeByDomain = savedPmodes;
            originalDefaultTruststore = savedTruststore;
            originalDefaultTruststore.setContent(new byte[]{0});

            final Throwable failure = assertThrows(Throwable.class, this::restoreMultiTenantTestState);
            LOG.info("Expected invalid truststore failure during cleanup; PMode restoration must still run", failure);
            assertTrue(failure instanceof eu.domibus.api.crypto.CryptoException
                    || failure instanceof org.opentest4j.MultipleFailuresError,
                    "Cleanup must report the invalid store, not an unrelated failure: " + failure);
            final byte[] expectedPmode = savedPmodes.get(DOMAIN);
            if (expectedPmode == null) {
                assertNull(pModeService.getCurrentPMode());
            } else {
                assertNotEquals(changedPmode.getId(), pModeService.getCurrentPMode().getId());
                assertArrayEquals(expectedPmode, pModeService.getPModeFile(pModeService.getCurrentPMode().getId()));
            }
        } finally {
            savedTruststore.setContent(savedStoreBytes);
            originalDefaultTruststore = savedTruststore;
            originalPmodeByDomain = savedPmodes;
            try {
                restoreMultiTenantTestState();
            } finally {
                // Property listeners in @AfterEach need a PMode before the original state is restored.
                originalPmodeByDomain = initialPmodes;
            }
        }
    }

    private void restoreMultiTenantTestState() {
        if (originalPmodeByDomain == null) {
            return;
        }

        try {
            assertAll("Restore all resources even if one restoration fails",
                    this::restoreDefaultTruststore,
                    this::restoreRedPrivateKeyAlias,
                    this::restoreRedKeystore,
                    () -> assertAll("Restore PMode in every captured domain",
                            originalPmodeByDomain.entrySet().stream()
                                    .map(entry -> () -> restoreDomainPmode(entry.getKey(), entry.getValue()))));
        } finally {
            originalPmodeByDomain = null;
            originalRedKeystore = null;
            originalDefaultTruststore = null;
            originalRedPrivateKeyAlias = null;
            redKeystoreReplaced = false;
            domainContextProvider.setCurrentDomain(DOMAIN);
        }
    }

    private void restoreDefaultTruststore() {
        if (originalDefaultTruststore == null) {
            LOG.debug("No default-domain truststore was captured; skipping its restoration");
            return;
        }
        domainContextProvider.setCurrentDomain(DOMAIN);
        final KeyStoreContentInfo currentTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        if (Arrays.equals(originalDefaultTruststore.getContent(), currentTruststore.getContent())) {
            LOG.debug("Default-domain truststore content is unchanged; skipping its restoration");
            return;
        }
        try {
            multiDomainCertificateProvider.replaceTrustStore(DOMAIN, originalDefaultTruststore);
        } catch (SameResourceCryptoException exception) {
            LOG.debug("Default-domain truststore entries are already restored despite different serialized bytes", exception);
        }
    }

    private void restoreRedPrivateKeyAlias() {
        if (originalRedPrivateKeyAlias == null) {
            LOG.debug("No red-domain private key alias was captured; skipping its restoration");
            return;
        }
        final Domain red = new Domain("red", "red");
        domainContextProvider.setCurrentDomain(red);
        domibusPropertyProvider.setProperty(red, DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, originalRedPrivateKeyAlias);
    }

    private void restoreRedKeystore() {
        if (!redKeystoreReplaced) {
            LOG.debug("Red-domain keystore was not replaced; skipping its restoration");
            return;
        }
        final Domain red = new Domain("red", "red");
        domainContextProvider.setCurrentDomain(red);
        multiDomainCertificateProvider.replaceKeyStore(red, originalRedKeystore);
    }

    private void restoreDomainPmode(Domain domain, byte[] originalPmode) {
        domainContextProvider.setCurrentDomain(domain);
        if (originalPmode == null) {
            LOG.debug("Removing test PMode because domain [{}] originally had none", domain);
            pModeTestService.deleteCurrentPMode();
            removeCachedPModeProvider(domain);
            return;
        }
        pModeService.updatePModeFile(originalPmode, "Restore PMode after dynamic discovery test");
    }

    @SuppressWarnings("unchecked")
    private void removeCachedPModeProvider(Domain domain) {
        Map<Domain, PModeProvider> providerMap = (Map<Domain, PModeProvider>) ReflectionTestUtils.getField(multiDomainPModeProvider, "providerMap");
        assertNotNull(providerMap);
        synchronized (providerMap) {
            providerMap.remove(domain);
        }
    }

    private List<Map<String, Object>> readSharedCertificatePartyRows(String schema) {
        return readPartyRows(schema, "blue_gw");
    }

    private List<Map<String, Object>> readPartyRows(String schema, String partyName) {
        return new JdbcTemplate(dataSource).queryForList(
                "SELECT p.ID_PK, p.NAME, p.ENDPOINT, p.IS_DYNAMIC, i.ID_PK AS IDENTIFIER_ID, i.PARTY_ID, i.FK_PARTY_ID_TYPE "
                        + "FROM " + schema + ".TB_PM_PARTY p JOIN " + schema + ".TB_PM_PARTY_IDENTIFIER i ON i.FK_PARTY = p.ID_PK "
                        + "WHERE p.NAME = ? ORDER BY i.ID_PK", partyName);
    }

    private void assertOnlyStaticPartyHasIdentifier(String schema, String identifier, String expectedPartyName) {
        assertPartyNamesWithIdentifier(schema, identifier, List.of(expectedPartyName));
    }

    private void assertPartyNamesWithIdentifier(String schema, String identifier, List<String> expectedPartyNames) {
        List<String> inMemoryPartyNames = multiDomainPModeProvider.getCurrentPModeProvider().findAllParties().stream()
                .filter(party -> partyHasIdentifier(party, identifier))
                .map(Party::getName).sorted().toList();
        assertEquals(expectedPartyNames, inMemoryPartyNames,
                "Unexpected active PMode parties for this identifier and type");

        List<String> persistedPartyNames = new JdbcTemplate(dataSource).queryForList(
                "SELECT p.NAME FROM " + schema + ".TB_PM_PARTY p "
                        + "JOIN " + schema + ".TB_PM_PARTY_IDENTIFIER i ON i.FK_PARTY = p.ID_PK "
                        + "JOIN " + schema + ".TB_PM_PARTY_ID_TYPE t ON t.ID_PK = i.FK_PARTY_ID_TYPE "
                        + "WHERE i.PARTY_ID = ? AND t.VALUE = ? ORDER BY p.NAME",
                String.class, identifier, AP_PARTY_ID_TYPE);
        assertEquals(expectedPartyNames, persistedPartyNames,
                "Unexpected persisted parties for this identifier and type");
    }

    private boolean partyHasIdentifier(Party party, String identifier) {
        for (Identifier partyIdentifier : party.getIdentifiers()) {
            if (StringUtils.equalsIgnoreCase(identifier, partyIdentifier.getPartyId())
                    && StringUtils.equalsIgnoreCase(AP_PARTY_ID_TYPE,
                    partyIdentifier.getPartyIdType().getValue())) {
                return true;
            }
        }
        return false;
    }

    private void assertStaticSharedCertificateParty(long partyId, String endpoint, List<String> identifiers) {
        assertStaticParty(partyId, "blue_gw", endpoint, identifiers);
    }

    private void assertStaticParty(long partyId, String partyName, String endpoint, List<String> identifiers) {
        final Party party = multiDomainPModeProvider.getCurrentPModeProvider().getPartyByName(partyName);
        assertNotNull(party);
        assertEquals(partyId, party.getEntityId());
        assertEquals(partyName, party.getName());
        assertFalse(party.isDynamic());
        assertEquals(endpoint, party.getEndpoint());
        assertEquals(identifiers, party.getIdentifiers().stream().map(identifier -> identifier.getPartyId()).sorted().toList());
        assertTrue(party.getIdentifiers().stream().allMatch(identifier ->
                "urn:fdc:peppol.eu:2017:identifiers:ap".equals(identifier.getPartyIdType().getValue())));
    }

    @Test
    public void rejectedStaticPullReceiverPreservesProcessAssociations() throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        final boolean originalRolesValidation = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED);
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION, Map.of(
                    "binding=\"push\"", "binding=\"pull\"",
                    "initiatorRole=\"defaultSenderRole\"", "initiatorRole=\"defaultReceiverRole\"",
                    "responderRole=\"defaultReceiverRole\"", "responderRole=\"defaultSenderRole\"",
                    "<initiatorParties>", "<responderParties>",
                    "</initiatorParties>", "</responderParties>",
                    "<initiatorParty name=\"blue_gw\"/>", "<responderParty name=\"blue_gw\"/>",
                    "</parties>", """
                            <party name="red_internal" endpoint="https://red.example.test/msh" allowChunking="false">
                                <identifier partyId="domibus-red" partyIdType="partyTypeUrn"/>
                            </party></parties>
                            """));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, true);
            final Process process = multiDomainPModeProvider.findAllProcesses().stream()
                    .filter(candidate -> "tc1Process".equals(candidate.getName())).findFirst().orElseThrow();
            final Set<Party> initiatorsBefore = new HashSet<>(process.getInitiatorParties());
            final Set<Party> respondersBefore = new HashSet<>(process.getResponderParties());
            final List<Map<String, Object>> staticRowsBefore = readPartyRows("test_domain1", "red_internal");
            final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
            final UserMessage message = buildStaticUserMessage(null, "blue_gw", "domibus-red");
            assertEquals("red_internal", multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.SENDING, ProcessingType.PULL, null,
                    DynamicDiscoveryValueSource.PARTY_TO).getReceiverParty());

            // In PULL the sender is the process responder. Reject a known but incompatible sender role.
            final PartyRole incompatibleRole = new PartyRole();
            incompatibleRole.setValue(message.getPartyInfo().getTo().getRoleValue());
            message.getPartyInfo().getFrom().setFromRole(incompatibleRole);
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.SENDING,
                            ProcessingType.PULL, null, DynamicDiscoveryValueSource.PARTY_TO));
            LOG.info("PULL message rejected for incompatible responder role; checking static receiver associations", error);
            assertEquals(ErrorCode.EBMS_0001, error.getErrorCodeObject());
            assertTrue(error.getMessage().contains("Process responder role"));
            assertEquals(countersBefore, lookupCounter, "PULL must not perform SMP lookup");
            assertEquals(staticRowsBefore, readPartyRows("test_domain1", "red_internal"));
            assertEquals(initiatorsBefore, new HashSet<>(process.getInitiatorParties()));
            assertEquals(respondersBefore, new HashSet<>(process.getResponderParties()),
                    "Rejected PULL must not add the static receiver to the process responder parties");
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, originalRolesValidation);
        }
    }

    private UserMessage buildStaticUserMessage(String finalRecipient, String fromIdentifier, String toIdentifier) {
        final UserMessage userMessage = buildUserMessage(finalRecipient);
        userMessage.setMessageId("EDELIVERY-17331-" + UUID.randomUUID());
        userMessage.getPartyInfo().getFrom().getFromPartyId().setValue(fromIdentifier);

        final PartyId toPartyId = new PartyId();
        toPartyId.setValue(toIdentifier);
        toPartyId.setType("urn:fdc:peppol.eu:2017:identifiers:ap");
        final PartyRole toRole = new PartyRole();
        toRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
        final To to = new To();
        to.setToPartyId(toPartyId);
        to.setToRole(toRole);
        userMessage.getPartyInfo().setTo(to);
        return userMessage;
    }

    @Test
    @Disabled("EDELIVERY-17392: bundled SMP parser does not retain final SMP 2.0 smb:ID; re-enable after parser compatibility is fixed")
    public void finalSmp20SchemaServiceIdentifierMustBeParsed() throws Exception {
        // Parser compatibility only: unsigned metadata without endpoints is allowed by the final XSD.
        // No injected EndpointInfo, SMP HTTP, signature validation or AS4 exchange is exercised here.
        final OasisSMP20ServiceMetadataReader metadataReader = new OasisSMP20ServiceMetadataReader();
        try (InputStream metadataXml = getClass().getResourceAsStream("/dynamicdiscovery/smp20-final-minimal.xml")) {
            assertNotNull(metadataXml, "Final SMP 2.0 fixture must be available");
            final var metadata = metadataReader.parseNative(metadataXml);
            assertNotNull(metadata.getServiceID(),
                    "The client must retain the final SMP 2.0 smb:ID as the service identifier");
            assertEquals("urn:edelivery:17392:document", metadata.getServiceID().getValue());
            assertEquals("0208:17392", metadata.getParticipantID().getValue());
        } finally {
            metadataReader.destroyUnmarshaller();
        }
    }

    @Test
    public void lookupFinalRecipientRegisteredOnSmp20() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        domibusPropertyProvider.setProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_TRANSPORTPROFILEAS_4, BDXR_TRANSPORT_PROFILE_AS4_20);

        certificateTestUtils.resetTruststore(KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12, KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12_PASSWORD);

        //clean up
        cleanBeforeLookup();

        //get the party identifying our Access Point
        final Party gatewayParty = multiDomainPModeProvider.getGatewayParty();
        final String gatewayPartyName = gatewayParty.getName();
        String expectedGatewayParty = "blue_gw";
        assertEquals(expectedGatewayParty, gatewayPartyName);

        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(FINAL_RECIPIENT20).getPartyName();
        LOG.info("---first lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT20, finalRecipient1PartyName);
        //we expect the party blue_gw certificate is not added in the truststore because it already exists
        //we expect the blue_gw is added in the Pmode responder parties
        doLookupForFinalRecipient(FINAL_RECIPIENT20, finalRecipient1PartyName, 3, 2, 1, 1);

        final SMPEndpoint endpoint = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint();
        final Map<String, X509Certificate> certificates = endpoint.getCertificates();
        final X509Certificate signatureCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Signature");
        final X509Certificate encryptionCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Encryption");

        assertEquals("bdxr-transport-ebms3-as4-v2p0", endpoint.getTransportProfile().getIdentifier());
        assertEquals(Set.of("http://www.w3.org/2002/03/xkms#Signature", "http://www.w3.org/2002/03/xkms#Encryption"), certificates.keySet());
        assertNotNull(signatureCertificate);
        assertNotNull(encryptionCertificate);
        assertInstanceOf(RSAPublicKey.class, signatureCertificate.getPublicKey());
        assertInstanceOf(RSAPublicKey.class, encryptionCertificate.getPublicKey());
        assertNotEquals(signatureCertificate.getPublicKey(), encryptionCertificate.getPublicKey());

        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider =
                (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        assertEquals(signatureCertificate, certificateResolver.getSignatureCertificate(certificates));
        assertEquals(encryptionCertificate, certificateResolver.getEncryptionCertificate(certificates));
        final EndpointInfo endpointInfo = new EndpointInfo(endpoint.getTransportProfile().getIdentifier(),
                endpoint.getAddress(), certificates);
        assertEquals("rsa", dynamicDiscoveryPModeProvider.getPartyEndpointInfo(endpointInfo, "fixture-check").getSecurityProfile(),
                "This IT uses the legacy security profile; the fixture does not prove AS4 2.0 dispatch");
    }

    @Test
    public void lookupWithMissingEncryptionCertificateMustNotModifyTruststore() throws Exception {
        final String finalRecipient = "0208:2001";
        final String signatureTypeCode = "http://www.w3.org/2002/03/xkms#Signature";
        final String unsupportedTypeCode = "urn:example:unsupported-certificate-purpose";
        final String transportProfile = "bdxr-transport-ebms3-as4-v1p0";
        final boolean originalSecurityProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);

            final SecurityProfileConfiguration securityProfileConfiguration =
                    securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertFalse(securityProfileConfiguration.isLegacyConfiguration());
            assertTrue(securityProfileConfiguration.isEncryptionEnabled());

            final Map<String, X509Certificate> completeCertificates =
                    participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signatureCertificate = completeCertificates.get(signatureTypeCode);
            final X509Certificate additionalCertificate = completeCertificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            assertNotNull(signatureCertificate);
            assertNotNull(additionalCertificate);

            final Map<String, X509Certificate> certificatesWithoutEncryptionPurpose = Map.of(
                    signatureTypeCode, signatureCertificate,
                    unsupportedTypeCode, additionalCertificate);
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, transportProfile, PROCESS_IDENTIFIER,
                    certificatesWithoutEncryptionPurpose);

            final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(
                    PARTY_NAME_20, securityProfileConfiguration, CertificatePurpose.SIGN);
            final List<StoreEntry> truststoreEntriesBeforeLookup =
                    new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signatureAlias));

            final EbMS3Exception exception = assertThrows(EbMS3Exception.class,
                    () -> doLookupForFinalRecipient(finalRecipient));
            LOG.info("Expected rejection of an incomplete SMP certificate bundle for final recipient [{}]",
                    finalRecipient, exception);
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, exception.getEbMS3ErrorCode());
            MatcherAssert.assertThat(exception.getMessage(), containsString("Could not find the encryption certificate"));

            assertEquals(truststoreEntriesBeforeLookup, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN),
                    "The incomplete SMP certificate bundle must not modify the truststore");
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signatureAlias),
                    "The signature certificate must not be written before the required encryption certificate is validated");
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE,
                    originalSecurityProfilesActive);
        }
    }

    /**
     * Controlled endpoint-map fixtures verify certificate selection and real truststore writes,
     * not SMP parsing or AS4 algorithm compatibility.
     */
    @ParameterizedTest
    @CsvSource({
            "http://www.w3.org/2002/03/xkms#Encryption",
            "http://www.w3.org/2002/03/xkms#Exchange",
            "single-certificate"
    })
    public void lookupWithSupportedCertificatesWritesRequiredProfileAliases(String encryptionTypeCode) throws Exception {
        final String finalRecipient = "0208:2002";
        final String signatureTypeCode = "http://www.w3.org/2002/03/xkms#Signature";
        final boolean originalSecurityProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertFalse(configuration.isLegacyConfiguration());
            assertTrue(configuration.isEncryptionEnabled());

            final Map<String, X509Certificate> existingCertificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signatureCertificate = existingCertificates.get(signatureTypeCode);
            final Map<String, X509Certificate> certificates = new HashMap<>();
            certificates.put(signatureTypeCode, signatureCertificate);
            X509Certificate expectedEncryptionCertificate = signatureCertificate;
            if (!"single-certificate".equals(encryptionTypeCode)) {
                expectedEncryptionCertificate = existingCertificates.get("http://www.w3.org/2002/03/xkms#Encryption");
                certificates.put(encryptionTypeCode, expectedEncryptionCertificate);
            }
            assertNotNull(signatureCertificate);
            assertNotNull(expectedEncryptionCertificate);
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);
            final int initialEntryCount = multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN).size();

            doLookupForFinalRecipient(finalRecipient);

            assertEquals(signatureCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN,
                    securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), configuration, CertificatePurpose.SIGN)));
            assertEquals(expectedEncryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN,
                    securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), configuration, CertificatePurpose.ENCRYPT)));
            assertEquals(initialEntryCount + 2, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN).size());
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalSecurityProfilesActive);
            }
        }
    }

    /**
     * Expiry must remove the aliases written by discovery, not treat the signing CN as an alias.
     * Uses the existing endpoint fixture with real PMode registration, persistence and truststore.
     */
    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    public void expiredDiscoveryRemovesActualSecurityProfileAliases(boolean sharedCertificate,
                                                                   boolean absentFromLoadedPmode) throws Exception {
        final String finalRecipient = "0208:step10-cleanup";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        capturePartyToLookupTestState();

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertFalse(configuration.isLegacyConfiguration());
            assertTrue(configuration.isEncryptionEnabled());

            final Map<String, X509Certificate> existingCertificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signatureCertificate = existingCertificates.get("http://www.w3.org/2002/03/xkms#Signature");
            final X509Certificate encryptionCertificate = sharedCertificate ? signatureCertificate
                    : existingCertificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            assertNotNull(signatureCertificate);
            assertNotNull(encryptionCertificate);
            if (!sharedCertificate) {
                assertNotEquals(signatureCertificate, encryptionCertificate);
            }
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER,
                    Map.of("http://www.w3.org/2002/03/xkms#Signature", signatureCertificate,
                            "http://www.w3.org/2002/03/xkms#Encryption", encryptionCertificate));

            doLookupForFinalRecipient(finalRecipient);

            final Party dynamicParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(dynamicParty);
            assertTrue(dynamicParty.isDynamic());
            assertNotNull(dynamicPartyDao.findDynamicParty(dynamicParty.getName()));
            final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(dynamicParty.getName(), configuration, CertificatePurpose.SIGN);
            final String encryptionAlias = securityProfileService.getCertificateAliasForPurpose(dynamicParty.getName(), configuration, CertificatePurpose.ENCRYPT);
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup);
            assertNotEquals(lookup.getCn(), signatureAlias);
            assertNotEquals(lookup.getCn(), encryptionAlias);
            assertNotEquals(signatureAlias, encryptionAlias);
            assertEquals(signatureCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signatureAlias));
            assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptionAlias));

            if (absentFromLoadedPmode) {
                // Keep the real discovery record in DB but simulate a node missing the dynamic party in memory.
                final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
                provider.getConfiguration().getBusinessProcesses().removeParty(dynamicParty);
                assertNull(multiDomainPModeProvider.getPartyByName(dynamicParty.getName()));
                assertNotNull(dynamicPartyDao.findDynamicParty(dynamicParty.getName()));
            }
            setDynamicDiscoveryTime(finalRecipient, DateUtils.addHours(new Date(), -25));
            dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(24, () -> false);

            assertAll("Expired discovery must remove its actual profile/purpose aliases and configuration",
                    () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signatureAlias),
                            "Expired DDC SIGN alias must be removed: " + signatureAlias),
                    () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptionAlias),
                            "Expired DDC ENCRYPT alias must be removed: " + encryptionAlias),
                    () -> assertNull(multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20))),
                    () -> assertNull(dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME_20))),
                    () -> assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient)),
                    () -> assertFalse(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(finalRecipient)));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName(PARTY_NAME_20)));
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    /**
     * The job's receiving-side sweep must not undo the active-lookup protection of its first phase.
     * Discovery updates the party before saving the lookup; their timestamps can straddle retention.
     */
    @Test
    public void cleanupJobPreservesDynamicPartyWithActiveLookup() throws Exception {
        final String finalRecipient = "0208:step10-active-cleanup";
        final String originalRetention = domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS);
        capturePartyToLookupTestState();
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            addParticipantConfiguration(finalRecipient, PARTY_NAME1, "peppol-transport-as4-v2_0", PROCESS_IDENTIFIER,
                    participantConfigurations.get(FINAL_RECIPIENT1).getCertificate());
            doLookupForFinalRecipient(finalRecipient);

            // Deterministically put the two timestamps on opposite sides of the retention cutoff.
            final Date retentionBoundary = DateUtils.addHours(new Date(), -24);
            final Party dynamicParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME1));
            assertNotNull(dynamicParty);
            assertTrue(dynamicParty.isDynamic());
            dynamicParty.setModificationTime(DateUtils.addMinutes(retentionBoundary, -1));
            setDynamicDiscoveryTime(finalRecipient, DateUtils.addMinutes(retentionBoundary, 1));
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup);
            final String expectedUrl = lookup.getFinalRecipientUrl();
            final X509Certificate expectedCertificate = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, expectedDynamicPartyName(PARTY_NAME1));
            assertNotNull(expectedCertificate);

            domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS, "24");
            executeDiscoveryCleanupJob();

            assertAll("Both cleanup phases must preserve a party with an active lookup",
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME1)), "Active lookup's party must remain in PMode"),
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1)), "Active lookup's party must remain persisted"),
                    () -> assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient)),
                    () -> assertEquals(expectedUrl, dynamicDiscoveryLookupService.getEndpointURL(finalRecipient)),
                    () -> assertEquals(expectedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, expectedDynamicPartyName(PARTY_NAME1))));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName(PARTY_NAME1)));
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS, originalRetention);
            }
        }
    }

    /**
     * Both sources share one dynamic party and its certificates but retain independent lookup URLs.
     * Legacy PARTY_TO rows without a key still count for expiry; they are not usable URL-cache hits.
     */
    @ParameterizedTest(name = "expired FR={0}, profiles={1}, shared cert={2}, legacy PT row={3}")
    @CsvSource({
            "true, false, true, false", "false, false, true, false",
            "true, true, true, false", "false, true, true, false",
            "true, true, false, false", "false, true, false, false",
            "true, false, true, true", "false, false, true, true",
            "true, true, true, true", "false, true, true, true",
            "true, true, false, true", "false, true, false, true"
    })
    public void cleanupPreservesMixedDiscoverySourcesUntilLastLookupExpires(boolean expireFinalRecipient,
                                                                           boolean profilesActive,
                                                                           boolean sharedCertificate,
                                                                           boolean legacyPartyToRow) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            fixture.ageLookups(expireFinalRecipient, legacyPartyToRow);
            executeDiscoveryCleanupJob();
            fixture.assertRetainedLookup(expireFinalRecipient, legacyPartyToRow);
            refreshPmode();
            executeDiscoveryCleanupJob();
            fixture.assertRetainedLookup(expireFinalRecipient, legacyPartyToRow);
            fixture.expireRemainingLookup();
            executeDiscoveryCleanupJob();
            fixture.assertFullyRemoved();
        }
    }

    private void executeDiscoveryCleanupJob() throws Exception {
        final DynamicDiscoveryPartiesCleanupJob job = applicationContext.getAutowireCapableBeanFactory()
                .createBean(DynamicDiscoveryPartiesCleanupJob.class);
        final DomibusQuartzStatusService quartzStatus = Mockito.mock(DomibusQuartzStatusService.class);
        Mockito.when(quartzStatus.isSchedulerRunning(Mockito.any())).thenReturn(true);
        ReflectionTestUtils.setField(job, "domibusQuartzStatusService", quartzStatus);
        job.executeJob(null, DOMAIN);
    }

    @ParameterizedTest(name = "profiles={0}, shared cert={1}")
    @CsvSource({"false, true", "true, true", "true, false"})
    public void cleanupPreservesActivePartyToContextWhenOtherLookupsExpire(boolean profilesActive,
                                                                         boolean sharedCertificate) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            fixture.discoverAnotherPartyToContext();
            fixture.expireOriginalLookups();
            executeDiscoveryCleanupJob();
            fixture.assertSecondPartyToContextRetained();
            refreshPmode();
            executeDiscoveryCleanupJob();
            fixture.assertSecondPartyToContextRetained();
            fixture.expireRemainingLookup();
            executeDiscoveryCleanupJob();
            fixture.assertFullyRemoved();
        }
    }

    /**
     * Defensive persisted-data case: normal discovery always writes a time, but the column is nullable.
     * An undated reference must not be ignored when another lookup for the same party has expired.
     */
    @ParameterizedTest(name = "profiles={0}, shared cert={1}")
    @CsvSource({"false, true", "true, true", "true, false"})
    public void cleanupPreservesPartyWithUndatedLookupAndExpiredOtherSource(boolean profilesActive,
                                                                          boolean sharedCertificate) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            fixture.ageLookups(true, false);
            fixture.clearPartyToLookupTime();
            executeDiscoveryCleanupJob();
            fixture.assertUndatedLookupResourcesRetained();
        }
    }

    /**
     * The sending URL must come from the message's discovery source, not the last URL written on its party.
     * Exercises the real endpoint selector used by the PUSH sender; this is not an AS4 dispatch test.
     */
    @ParameterizedTest(name = "profiles={0}, shared cert={1}")
    @CsvSource({"false, true", "true, true", "true, false"})
    public void partyToSendingEndpointUsesItsLookupAfterFinalRecipientDiscovery(boolean profilesActive,
                                                                              boolean sharedCertificate) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            final UserMessage userMessage = fixture.buildPartyToMessage();
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            final Party receiverParty = multiDomainPModeProvider.getPartyByName(exchange.getReceiverParty());
            assertTrue(receiverParty.isDynamic());
            assertEquals(fixture.expectedPartyProfile, receiverParty.getSecurityProfile());
            fixture.assertCertificatesPresent();
            assertNotEquals(fixture.partyToUrl, receiverParty.getEndpoint(),
                    "The fixture must distinguish the PARTY_TO lookup URL from the shared PMode endpoint");

            final String receiverUrl = pModeService.getReceiverPartyEndpoint(receiverParty.getName(),
                    receiverParty.getEndpoint(), receiverParty.isDynamic(), userMessage, DynamicDiscoveryValueSource.PARTY_TO);

            assertEquals(fixture.partyToUrl, receiverUrl,
                    "PARTY_TO sending must use its own lookup URL, not the URL last discovered through FINAL_RECIPIENT");
        }
    }

    /** Real discovery registration and persistence; only the SMP endpoint and scheduler state are simulated. */
    @ParameterizedTest(name = "profiles={0}, shared cert={1}, legacy row={2}, cached metadata={3}")
    @CsvSource({"false, true, false, true", "false, true, true, false",
            "true, true, false, true", "true, true, true, false",
            "true, false, false, true", "true, false, true, false"})
    public void partyToSendingRestoresMissingKeyedLookup(boolean profilesActive, boolean sharedCertificate,
                                                        boolean legacyRow, boolean cachedMetadata) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(fixture.partyToLookupKey);
            if (legacyRow) {
                lookup.setLookupKey(null);
                dynamicDiscoveryLookupDao.createOrUpdate(lookup);
            } else {
                dynamicDiscoveryLookupDao.deleteAll(List.of(lookup));
            }
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(fixture.partyToLookupKey));
            if (!cachedMetadata) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.partyToLookupKey);
            }
            final int smpCallsBefore = getLookupCounter(fixture.partyIdentifier);
            final UserMessage message = fixture.buildPartyToMessage();
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            final Party receiver = multiDomainPModeProvider.getPartyByName(exchange.getReceiverParty());
            assertEquals(fixture.partyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(fixture.partyToLookupKey));
            assertEquals(fixture.partyToUrl, pModeService.getReceiverPartyEndpoint(receiver.getName(),
                    receiver.getEndpoint(), receiver.isDynamic(), message, DynamicDiscoveryValueSource.PARTY_TO));
            assertEquals(smpCallsBefore + (cachedMetadata ? 0 : 1), getLookupCounter(fixture.partyIdentifier),
                    "Restoration must reuse cached metadata, calling SMP only on a metadata cache miss");
            assertEquals(fixture.finalRecipientUrl, dynamicDiscoveryLookupService.getEndpointURL(fixture.finalRecipient));
            fixture.assertCertificatesPresent();
        }
    }

    @ParameterizedTest(name = "profiles={0}, shared cert={1}")
    @CsvSource({"false, true", "true, true", "true, false"})
    public void partyToSendingSelectsItsContextAfterCleanupAndReload(boolean profilesActive,
                                                                  boolean sharedCertificate) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(sharedCertificate);
            fixture.discoverAnotherPartyToContext();
            final UserMessage firstMessage = fixture.buildPartyToMessage();
            final UserMessage secondMessage = fixture.buildSecondPartyToMessage();
            final Party receiver = multiDomainPModeProvider.getPartyByName(fixture.partyName);
            assertEquals(fixture.partyToUrl, pModeService.getReceiverPartyEndpoint(receiver.getName(),
                    receiver.getEndpoint(), receiver.isDynamic(), firstMessage, DynamicDiscoveryValueSource.PARTY_TO));
            assertEquals(fixture.secondPartyToUrl, pModeService.getReceiverPartyEndpoint(receiver.getName(),
                    receiver.getEndpoint(), receiver.isDynamic(), secondMessage, DynamicDiscoveryValueSource.PARTY_TO));
            fixture.expireOriginalLookups();
            executeDiscoveryCleanupJob();
            refreshPmode();
            fixture.assertSecondPartyToContextRetained();
            final Party restoredReceiver = multiDomainPModeProvider.getPartyByName(fixture.partyName);
            assertEquals(fixture.secondPartyToUrl, pModeService.getReceiverPartyEndpoint(restoredReceiver.getName(),
                    restoredReceiver.getEndpoint(), restoredReceiver.isDynamic(), secondMessage, DynamicDiscoveryValueSource.PARTY_TO));
        }
    }

    /** Real discovery registration and persistence; only the SMP endpoint and scheduler state are simulated. */
    private class MixedCleanupFixture implements AutoCloseable {
        private final String finalRecipient = "0208:step10-mixed-cleanup";
        private final String finalRecipientUrl = "http://localhost:9090/step10-final-recipient/msh";
        private final String partyToUrl = "http://localhost:9090/step10-party-to/msh";
        private final boolean profilesActive;
        private final String partyIdentifier;
        private final String partyName;
        private final boolean originalProfilesActive;
        private final String originalRetention;
        private final FinalRecipientConfiguration originalPartyFixture;
        private final Map<String, X509Certificate> expectedCertificates = new HashMap<>();
        private String partyToLookupKey;
        private String secondPartyToLookupKey;
        private final String secondPartyToUrl = "http://localhost:9090/step10-party-to-test-service/msh";
        private String expectedPartyProfile;

        private MixedCleanupFixture(boolean profilesActive) {
            this.profilesActive = profilesActive;
            partyIdentifier = profilesActive ? PARTY_NAME_20 : PARTY_NAME1;
            partyName = expectedDynamicPartyName(partyIdentifier);
            originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
            originalRetention = domibusPropertyProvider.getProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS);
            originalPartyFixture = participantConfigurations.get(partyIdentifier);
            capturePartyToLookupTestState();
        }

        private void discoverBothSources(boolean sharedCertificate) throws Exception {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, profilesActive);
            domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS, "24");
            registerEndpoints(sharedCertificate);
            final UserMessage partyToMessage = buildPartyToMessage();
            partyToLookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(partyToMessage, DynamicDiscoveryValueSource.PARTY_TO);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(
                    partyToMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            doLookupForFinalRecipient(finalRecipient);
            assertEquals(2, dynamicDiscoveryLookupDao.findAll().size());
            expectedPartyProfile = multiDomainPModeProvider.getPartyByName(partyName).getSecurityProfile();
            assertEquals(partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getPartyName());
            assertEquals(partyName, dynamicDiscoveryLookupDao.findByPartyToLookupKey(partyToLookupKey).getPartyName());
            assertEquals(finalRecipientUrl, dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
            assertEquals(partyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey));
            assertCertificatesPresent();
        }

        private void registerEndpoints(boolean sharedCertificate) {
            final X509Certificate signatureCertificate = participantConfigurations.get(profilesActive ? FINAL_RECIPIENT20 : FINAL_RECIPIENT1).getCertificate();
            final X509Certificate encryptionCertificate = sharedCertificate ? signatureCertificate
                    : participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates().get("http://www.w3.org/2002/03/xkms#Encryption");
            final Map<String, X509Certificate> certificates = Map.of(
                    "http://www.w3.org/2002/03/xkms#Signature", signatureCertificate,
                    "http://www.w3.org/2002/03/xkms#Encryption", encryptionCertificate);
            final String transportProfile = profilesActive ? "bdxr-transport-ebms3-as4-v1p0" : TRANSPORT_PROFILE;
            participantConfigurations.put(finalRecipient, new FinalRecipientConfiguration(signatureCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpointWithMultipleCertificates(PROCESS_IDENTIFIER, transportProfile, finalRecipientUrl, certificates), partyIdentifier));
            participantConfigurations.put(partyIdentifier, new FinalRecipientConfiguration(signatureCertificate,
                    DynamicDiscoveryFactoryTest.buildEndpointWithMultipleCertificates(PROCESS_IDENTIFIER, transportProfile, partyToUrl, certificates), partyIdentifier));
            final SecurityProfileConfiguration configuration = profilesActive
                    ? securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa") : null;
            expectedCertificates.put(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN), signatureCertificate);
            expectedCertificates.put(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.ENCRYPT), encryptionCertificate);
            assertEquals(profilesActive ? 2 : 1, expectedCertificates.size());
        }

        private void ageLookups(boolean expireFinalRecipient, boolean legacyPartyToRow) {
            final Date expiredTime = DateUtils.addHours(new Date(), -25);
            final Date activeTime = new Date();
            setDynamicDiscoveryTime(finalRecipient, expireFinalRecipient ? expiredTime : activeTime);
            final DynamicDiscoveryLookupEntity partyToLookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(partyToLookupKey);
            partyToLookup.setDynamicDiscoveryTime(expireFinalRecipient ? activeTime : expiredTime);
            if (legacyPartyToRow) {
                // Model a pre-LOOKUP_KEY row after creating the party and lookup through discovery.
                partyToLookup.setLookupKey(null);
            }
            dynamicDiscoveryLookupDao.createOrUpdate(partyToLookup);
            multiDomainPModeProvider.getPartyByName(partyName).setModificationTime(expiredTime);
        }

        private void discoverAnotherPartyToContext() throws Exception {
            final UserMessage message = buildSecondPartyToMessage();
            secondPartyToLookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(message, DynamicDiscoveryValueSource.PARTY_TO);
            assertNotEquals(partyToLookupKey, secondPartyToLookupKey);
            final FinalRecipientConfiguration fixture = participantConfigurations.get(partyIdentifier);
            final String transportProfile = profilesActive ? "bdxr-transport-ebms3-as4-v1p0" : TRANSPORT_PROFILE;
            fixture.setEndpoint(DynamicDiscoveryFactoryTest.buildEndpointWithMultipleCertificates(
                    new SMPProcessIdentifier(message.getService().getValue(), message.getService().getType()),
                    transportProfile, secondPartyToUrl, fixture.getEndpoint().getCertificates()));
            // Exercise discovery registration directly; this is not proof of the send-time cache decision.
            final DynamicDiscoveryPModeProvider provider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            provider.lookupAndUpdateConfigurationForToPartyId(secondPartyToLookupKey, message, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(3, dynamicDiscoveryLookupDao.findAll().size());
            assertEquals(partyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey));
            assertEquals(secondPartyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(secondPartyToLookupKey));
        }

        private UserMessage buildSecondPartyToMessage() {
            final UserMessage message = buildPartyToMessage();
            // Use the other leg already present in PModeDynamicDiscovery.xml, not an invented process.
            message.getService().setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/service");
            message.getService().setType(null);
            message.getAction().setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/test");
            return message;
        }

        private UserMessage buildPartyToMessage() {
            final UserMessage message = buildUserMessage(null);
            setToPartyIdentifier(message, partyIdentifier, AP_PARTY_ID_TYPE);
            final PartyRole receiverRole = new PartyRole();
            receiverRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
            message.getPartyInfo().getTo().setToRole(receiverRole);
            return message;
        }

        private void expireOriginalLookups() {
            final Date expiredTime = DateUtils.addHours(new Date(), -25);
            setDynamicDiscoveryTime(finalRecipient, expiredTime);
            final DynamicDiscoveryLookupEntity firstPartyTo = dynamicDiscoveryLookupDao.findByPartyToLookupKey(partyToLookupKey);
            firstPartyTo.setDynamicDiscoveryTime(expiredTime);
            dynamicDiscoveryLookupDao.createOrUpdate(firstPartyTo);
            multiDomainPModeProvider.getPartyByName(partyName).setModificationTime(expiredTime);
        }

        private void clearPartyToLookupTime() {
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(partyToLookupKey);
            lookup.setDynamicDiscoveryTime(null);
            dynamicDiscoveryLookupDao.createOrUpdate(lookup);
            assertNull(dynamicDiscoveryLookupDao.findByPartyToLookupKey(partyToLookupKey).getDynamicDiscoveryTime());
        }

        private void assertUndatedLookupResourcesRetained() {
            assertAll("An undated reference must protect its party and required certificate aliases",
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(partyName), "Referenced party must remain in PMode"),
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(partyName), "Referenced dynamic party must remain persisted"),
                    this::assertCertificatesPresent,
                    () -> assertEquals(1, dynamicDiscoveryLookupDao.findAll().size()),
                    () -> assertEquals(partyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey)),
                    () -> assertNull(dynamicDiscoveryLookupService.getEndpointURL(finalRecipient)));
        }

        private void assertSecondPartyToContextRetained() throws Exception {
            assertPartyAndCertificatesPresent();
            assertEquals(1, dynamicDiscoveryLookupDao.findAll().size());
            assertEquals(secondPartyToLookupKey, dynamicDiscoveryLookupDao.findAll().get(0).getLookupKey());
            assertNull(dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey));
            assertEquals(secondPartyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(secondPartyToLookupKey));
        }

        private void assertRetainedLookup(boolean expiredFinalRecipient, boolean legacyPartyToRow) throws Exception {
            assertPartyAndCertificatesPresent();
            assertEquals(1, dynamicDiscoveryLookupDao.findAll().size());
            final DynamicDiscoveryLookupEntity retained = dynamicDiscoveryLookupDao.findAll().get(0);
            assertEquals(expiredFinalRecipient ? DynamicDiscoveryValueSource.PARTY_TO : DynamicDiscoveryValueSource.FINAL_RECIPIENT,
                    retained.getDynamicDiscoveryValueSource());
            assertEquals(expiredFinalRecipient ? partyToUrl : finalRecipientUrl, retained.getFinalRecipientUrl());
            assertEquals(expiredFinalRecipient ? null : finalRecipientUrl, dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
            assertEquals(expiredFinalRecipient && !legacyPartyToRow ? partyToUrl : null,
                    dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey));
        }

        private void assertPartyAndCertificatesPresent() throws Exception {
            final Party party = multiDomainPModeProvider.getPartyByName(partyName);
            assertNotNull(party, "An active lookup must preserve the party in PMode");
            assertTrue(party.isDynamic());
            assertTrue(partyHasIdentifier(party, partyIdentifier));
            assertEquals(expectedPartyProfile, party.getSecurityProfile());
            assertNotNull(dynamicPartyDao.findDynamicParty(partyName));
            assertCertificatesPresent();
        }

        private void assertCertificatesPresent() throws Exception {
            for (Map.Entry<String, X509Certificate> expected : expectedCertificates.entrySet()) {
                assertEquals(expected.getValue(), multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, expected.getKey()),
                        "Required certificate must remain under alias " + expected.getKey());
            }
        }

        private void expireRemainingLookup() {
            final List<DynamicDiscoveryLookupEntity> remainingLookups = dynamicDiscoveryLookupDao.findAll();
            assertEquals(1, remainingLookups.size());
            final DynamicDiscoveryLookupEntity remaining = remainingLookups.get(0);
            remaining.setDynamicDiscoveryTime(DateUtils.addHours(new Date(), -25));
            dynamicDiscoveryLookupDao.createOrUpdate(remaining);
        }

        private void assertFullyRemoved() throws Exception {
            assertNull(multiDomainPModeProvider.getPartyByName(partyName));
            assertNull(dynamicPartyDao.findDynamicParty(partyName));
            assertTrue(dynamicDiscoveryLookupDao.findAll().isEmpty());
            assertNull(dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(partyToLookupKey));
            if (secondPartyToLookupKey != null) {
                assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(secondPartyToLookupKey));
            }
            for (String alias : expectedCertificates.keySet()) {
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, alias), "Expired alias must be removed: " + alias);
            }
        }

        @Override
        public void close() {
            domainContextProvider.setCurrentDomain(DOMAIN);
            participantConfigurations.remove(finalRecipient);
            if (originalPartyFixture == null) {
                participantConfigurations.remove(partyIdentifier);
            } else {
                participantConfigurations.put(partyIdentifier, originalPartyFixture);
            }
            lookupCounter.remove(finalRecipient);
            lookupCounter.remove(partyIdentifier);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, getFinalRecipientCacheKey(finalRecipient));
            if (partyToLookupKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, partyToLookupKey);
            }
            if (secondPartyToLookupKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, secondPartyToLookupKey);
            }
            try {
                multiDomainPModeProvider.removePartiesAndPersist(List.of(partyName));
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
                domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_CLEAN_RETENTION_HOURS, originalRetention);
            }
        }
    }

    /**
     * DDC must use the receiving party's profile before the leg profile, as sending does.
     * The endpoint-map fixture isolates alias selection, not SMP parsing or AS4 delivery.
     */
    @Test
    public void lookupUsesDynamicPartySecurityProfileBeforeLegProfile() throws Exception {
        final String finalRecipient = "0208:2003";
        final String rsaBstEnabledProperty = "domibus.security.profile.rsa_bst.enabled";
        final String originalRsaBstEnabled = domibusPropertyProvider.getProperty(DOMAIN, rsaBstEnabledProperty);
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, rsaBstEnabledProperty, true);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("profile=\"rsa\"", "profile=\"rsa_bst\""));

            final SecurityProfileConfiguration partyProfile = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            final SecurityProfileConfiguration legProfile = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa_bst");
            assertNotNull(partyProfile);
            assertNotNull(legProfile);
            assertFalse(partyProfile.isLegacyConfiguration());
            assertFalse(legProfile.isLegacyConfiguration());
            assertTrue(partyProfile.isEncryptionEnabled());
            assertTrue(legProfile.isEncryptionEnabled());

            final Map<String, X509Certificate> existingCertificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signatureCertificate = existingCertificates.get("http://www.w3.org/2002/03/xkms#Signature");
            final X509Certificate encryptionCertificate = existingCertificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            assertNotNull(signatureCertificate);
            assertNotNull(encryptionCertificate);
            assertNotEquals(signatureCertificate, encryptionCertificate);
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER,
                    Map.of("http://www.w3.org/2002/03/xkms#Signature", signatureCertificate,
                            "http://www.w3.org/2002/03/xkms#Encryption", encryptionCertificate));

            final String partySignAlias = securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), partyProfile, CertificatePurpose.SIGN);
            final String partyEncryptAlias = securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), partyProfile, CertificatePurpose.ENCRYPT);
            final String legSignAlias = securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), legProfile, CertificatePurpose.SIGN);
            final String legEncryptAlias = securityProfileService.getCertificateAliasForPurpose(expectedDynamicPartyName(PARTY_NAME_20), legProfile, CertificatePurpose.ENCRYPT);
            for (String alias : List.of(partySignAlias, partyEncryptAlias, legSignAlias, legEncryptAlias)) {
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, alias),
                        "Fixture must start without receiver certificates under alias " + alias);
            }

            doLookupForFinalRecipient(finalRecipient);

            final Party receiverParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(receiverParty);
            assertTrue(receiverParty.isDynamic());
            assertEquals("rsa", receiverParty.getSecurityProfile());
            assertEquals("rsa_bst", multiDomainPModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
            assertAll("DDC certificate aliases must follow the receiver party profile, not the leg profile",
                    () -> assertEquals(signatureCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partySignAlias),
                            "SIGN must use the receiver party's rsa profile"),
                    () -> assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyEncryptAlias),
                            "ENCRYPT must use the receiver party's rsa profile"),
                    () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, legSignAlias),
                            "DDC must not write SIGN under the overridden leg profile"),
                    () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, legEncryptAlias),
                            "DDC must not write ENCRYPT under the overridden leg profile"));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
                domibusPropertyProvider.setProperty(DOMAIN, rsaBstEnabledProperty, originalRsaBstEnabled);
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    @Test
    public void dynamicPartySecurityProfileIsPersistedBeforePmodeReload() throws Exception {
        final String finalRecipient = "0208:2005";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);

            doLookupForFinalRecipient(finalRecipient);

            final Party configuredParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(configuredParty);
            assertEquals("rsa", configuredParty.getSecurityProfile(),
                    "The discovery result must select the RSA security profile before persistence");

            final DynamicParty persistedParty = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(persistedParty);
            assertEquals("rsa", persistedParty.getSecurityProfile(),
                    "The selected security profile must be persisted for PMode reload and cluster propagation");

            refreshPmode();

            final Party reloadedParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(reloadedParty);
            assertEquals("rsa", reloadedParty.getSecurityProfile(),
                    "The persisted security profile must be restored into the in-memory PMode");
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void dynamicPartyInitiatorAndResponderAssociationsSurvivePmodeReload(boolean sameProcess) throws Exception {
        final String finalRecipient = "0208:2006";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            final Map<String, String> processChanges = Map.of("</businessProcesses>", """
                            <process name="incomingDynamicReloadProcess" mep="oneway" binding="push"
                                     initiatorRole="defaultSenderRole" responderRole="defaultReceiverRole">
                                <responderParties><responderParty name="blue_gw"/></responderParties>
                                <legs><leg name="pushTestcase1tc1Action"/></legs>
                            </process></businessProcesses>
                            """);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION, processChanges);
            final byte[] uploadedPmode = pModeService.getPModeFile(pModeService.getCurrentPMode().getId());
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);

            final UserMessage incomingMessage = buildStaticUserMessage(null, PARTY_NAME_20, "blue_gw");
            final MessageExchangeConfiguration incomingExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    incomingMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(expectedDynamicPartyName(PARTY_NAME_20), incomingExchange.getSenderParty());

            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);
            doLookupForFinalRecipient(finalRecipient);

            final Party configuredParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(configuredParty);
            assertTrue(configuredParty.isDynamic());
            assertEquals(PARTY_NAME_20, configuredParty.getIdentifiers().getFirst().getPartyId());
            assertEquals(AP_PARTY_ID_TYPE, configuredParty.getIdentifiers().getFirst().getPartyIdType().getValue());
            final Process outgoingProcess = multiDomainPModeProvider.findAllProcesses().stream()
                    .filter(process -> "tc1Process".equals(process.getName()))
                    .findFirst().orElseThrow();
            if (sameProcess) {
                // Keep the local gateway as initiator and persist an additional dynamic-party association.
                // Reload must restore both roles even when they belong to the same process.
                outgoingProcess.getInitiatorParties().add(configuredParty);
                final DynamicDiscoveryPModeProvider provider =
                        (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
                provider.persistAndSignal(configuredParty);
            }
            final String incomingProcessName = sameProcess ? "tc1Process" : "incomingDynamicReloadProcess";
            final Process incomingProcess = multiDomainPModeProvider.findAllProcesses().stream()
                    .filter(process -> incomingProcessName.equals(process.getName()))
                    .findFirst().orElseThrow();
            assertTrue(outgoingProcess.getResponderParties().contains(configuredParty),
                    "The sending flow must associate the dynamic party as responder before reload");
            assertTrue(incomingProcess.getInitiatorParties().contains(configuredParty),
                    "The dynamic party must be associated as initiator before reload");

            // Use the production upload service, not the setup helper that deletes the existing PMode.
            pModeService.updatePModeFile(uploadedPmode, "Restore dynamic initiator and responder associations");

            final Party reloadedParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(reloadedParty);
            assertEquals(PARTY_NAME_20, reloadedParty.getIdentifiers().getFirst().getPartyId());
            assertEquals(AP_PARTY_ID_TYPE, reloadedParty.getIdentifiers().getFirst().getPartyIdType().getValue());
            final Process reloadedOutgoingProcess = multiDomainPModeProvider.findAllProcesses().stream()
                    .filter(process -> "tc1Process".equals(process.getName()))
                    .findFirst().orElseThrow();
            final Process reloadedIncomingProcess = multiDomainPModeProvider.findAllProcesses().stream()
                    .filter(process -> incomingProcessName.equals(process.getName()))
                    .findFirst().orElseThrow();
            assertTrue(reloadedOutgoingProcess.getResponderParties().contains(reloadedParty),
                    "PMode reload must restore the dynamic responder association");
            assertTrue(reloadedIncomingProcess.getInitiatorParties().contains(reloadedParty),
                    "PMode reload must restore the dynamic initiator association");
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    getFinalRecipientCacheKey(finalRecipient));
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    @Test
    public void incomingRejectedKnownDynamicSenderPreservesConfiguration() throws Exception {
        final String finalRecipient = "0208:2008";
        final String secondaryPartyIdentifier = "incoming-existing-sender-secondary";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final boolean originalRolesValidation = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("</businessProcesses>", """
                            <process name="incomingDynamicPreservationProcess" mep="oneway" binding="push"
                                     initiatorRole="defaultSenderRole" responderRole="defaultReceiverRole">
                                <responderParties><responderParty name="blue_gw"/></responderParties>
                                <legs><leg name="pushTestcase1tc1Action"/></legs>
                            </process></businessProcesses>
                            """));
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, true);

            // Use real discovery registration and persistence; only the external SMP result is simulated.
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);
            doLookupForFinalRecipient(finalRecipient);
            final DynamicDiscoveryPModeProvider provider =
                    (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            final Party sender = provider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertTrue(sender.isDynamic());
            assertEquals("rsa", sender.getSecurityProfile());
            final Identifier secondaryIdentifier = new Identifier();
            secondaryIdentifier.setPartyId(secondaryPartyIdentifier);
            secondaryIdentifier.setPartyIdType(sender.getIdentifiers().getFirst().getPartyIdType());
            sender.getIdentifiers().add(secondaryIdentifier);
            provider.persistAndSignal(sender);

            final List<Identifier> identifiersBefore = new ArrayList<>(sender.getIdentifiers());
            final String endpointBefore = sender.getEndpoint();
            final DynamicParty persistedBefore = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME_20));
            assertEquals("rsa", persistedBefore.getSecurityProfile());
            assertEquals(2, persistedBefore.getIdentifiers().size());
            final List<DynamicIdentifier> persistedIdentifiersBefore = new ArrayList<>(persistedBefore.getIdentifiers());
            final Process incomingProcess = provider.findAllProcesses().stream()
                    .filter(process -> "incomingDynamicPreservationProcess".equals(process.getName()))
                    .findFirst().orElseThrow();
            assertFalse(incomingProcess.getInitiatorParties().contains(sender));
            assertFalse(persistedBefore.isInitiatorForProcess(incomingProcess));

            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            final String signAlias = securityProfileService.getCertificateAliasForPurpose(sender.getName(), configuration, CertificatePurpose.SIGN);
            final String encryptAlias = securityProfileService.getCertificateAliasForPurpose(sender.getName(), configuration, CertificatePurpose.ENCRYPT);
            final X509Certificate signingCertificate = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias);
            final X509Certificate encryptionCertificate = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias);
            assertNotNull(signingCertificate);
            assertNotNull(encryptionCertificate);
            assertNotEquals(signingCertificate, encryptionCertificate);
            final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);

            // A known sender already matches a dynamic-initiator process without adding explicit membership.
            final UserMessage incomingMessage = buildStaticUserMessage(null, PARTY_NAME_20, "blue_gw");
            assertEquals(expectedDynamicPartyName(PARTY_NAME_20), multiDomainPModeProvider.findUserMessageExchangeContext(
                    incomingMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null,
                    DynamicDiscoveryValueSource.PARTY_TO).getSenderParty());
            assertEquals(identifiersBefore, sender.getIdentifiers());
            assertEquals("rsa", sender.getSecurityProfile());

            // Change only the From role to a known but incompatible role: fallback must not damage the sender.
            final PartyRole incompatibleRole = new PartyRole();
            incompatibleRole.setValue(incomingMessage.getPartyInfo().getTo().getRoleValue());
            incomingMessage.getPartyInfo().getFrom().setFromRole(incompatibleRole);
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(incomingMessage, MSHRole.RECEIVING,
                            ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            LOG.info("Incoming message [{}] rejected for an incompatible initiator role; checking existing sender preservation",
                    incomingMessage.getMessageId(), error);
            assertEquals(ErrorCode.EBMS_0001, error.getErrorCodeObject());
            assertEquals(incomingMessage.getMessageId(), error.getRefToMessageId());
            assertTrue(error.getMessage().contains("Process initiator role:[defaultSenderRole] does not match [defaultReceiverRole]"));

            final Party preservedSender = provider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            final DynamicParty persistedAfter = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(persistedAfter);
            assertAll("Rejected incoming message must preserve the existing dynamic sender",
                    () -> assertEquals("rsa", preservedSender.getSecurityProfile(), "Incoming must preserve the outbound security profile"),
                    () -> assertEquals(identifiersBefore, preservedSender.getIdentifiers(), "Incoming must preserve all PartyId/type pairs"),
                    () -> assertEquals(endpointBefore, preservedSender.getEndpoint()),
                    () -> assertTrue(preservedSender.isDynamic()),
                    () -> assertEquals("rsa", persistedAfter.getSecurityProfile(), "Persisted security profile must remain unchanged"),
                    () -> assertEquals(persistedIdentifiersBefore, persistedAfter.getIdentifiers(), "Persisted identities must remain unchanged"),
                    () -> assertEquals(endpointBefore, persistedAfter.getEndpoint()),
                    () -> assertFalse(incomingProcess.getInitiatorParties().contains(preservedSender), "Rejected message must not add an ineligible process association"),
                    () -> assertFalse(persistedAfter.isInitiatorForProcess(incomingProcess), "Rejected association must not be persisted"),
                    () -> assertEquals(signingCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias)),
                    () -> assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias)),
                    () -> assertEquals(countersBefore, lookupCounter, "Receiving must not perform an SMP lookup"));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            try {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                        getFinalRecipientCacheKey(finalRecipient));
                deleteAllFinalRecipients();
                multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName(PARTY_NAME_20)));
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED, originalRolesValidation);
            }
        }
    }

    @Test
    public void dynamicPartyInternalNameAndIdentifierRemainDistinctAfterPmodeReload() throws Exception {
        final String partyIdentifier = "reload-party-id";
        final String secondaryPartyIdentifier = "reload-party-secondary-id";
        final String internalPartyName = "dyn_disc_reload_party_0123456789abcdef";
        final String endpoint = "https://reload.example.test/domibus/services/msh";
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));

        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();
        domainContextProvider.setCurrentDomain(DOMAIN);
        final DynamicDiscoveryPModeProvider provider =
                (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();

        try {
            final Party dynamicParty = provider.createOrUpdateParty(
                    partyIdentifier, AP_PARTY_ID_TYPE, endpoint, "rsa");
            dynamicParty.setName(internalPartyName);
            final Identifier secondaryIdentifier = new Identifier();
            secondaryIdentifier.setPartyId(secondaryPartyIdentifier);
            secondaryIdentifier.setPartyIdType(dynamicParty.getIdentifiers().getFirst().getPartyIdType());
            dynamicParty.getIdentifiers().add(secondaryIdentifier);
            provider.persistAndSignal(dynamicParty);

            final DynamicParty persistedParty = dynamicPartyDao.findDynamicParty(internalPartyName);
            assertNotNull(persistedParty);
            assertEquals(internalPartyName, persistedParty.getName());
            assertEquals(partyIdentifier, persistedParty.getIdentifiers().getFirst().getPartyId());
            assertEquals(AP_PARTY_ID_TYPE, persistedParty.getIdentifiers().getFirst().getPartyIdTypeValue());
            assertTrue(persistedParty.getIdentifiers().stream()
                    .anyMatch(identifier -> secondaryPartyIdentifier.equals(identifier.getPartyId())
                            && AP_PARTY_ID_TYPE.equals(identifier.getPartyIdTypeValue())));
            assertEquals("rsa", persistedParty.getSecurityProfile());

            try (InputStream pMode = new ClassPathResource(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION).getInputStream()) {
                pModeService.updatePModeFile(IOUtils.toByteArray(pMode), "Reload dynamic party with distinct internal name");
            }

            final Party reloadedParty = multiDomainPModeProvider.getPartyByName(internalPartyName);
            assertNotNull(reloadedParty);
            assertEquals(internalPartyName, reloadedParty.getName());
            assertEquals(partyIdentifier, reloadedParty.getIdentifiers().getFirst().getPartyId(),
                    "Reload must not replace the wire PartyId with the internal PMode party name");
            assertEquals(AP_PARTY_ID_TYPE, reloadedParty.getIdentifiers().getFirst().getPartyIdType().getValue());
            assertTrue(reloadedParty.getIdentifiers().stream()
                    .anyMatch(identifier -> secondaryPartyIdentifier.equals(identifier.getPartyId())
                            && AP_PARTY_ID_TYPE.equals(identifier.getPartyIdType().getValue())),
                    "Reload must preserve every persisted PartyId and type");
            assertEquals(endpoint, reloadedParty.getEndpoint());
            assertEquals("rsa", reloadedParty.getSecurityProfile());
        } finally {
            provider.removePartiesAndPersist(List.of(internalPartyName, partyIdentifier));
        }
    }

    @Test
    public void rejectedDynamicPartyReloadPreservesDatabaseAndInMemoryPmode() throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final DynamicDiscoveryPModeProvider provider =
                (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        final String partyIdentifier = "reload-conflict-primary";
        final String secondaryPartyIdentifier = "reload-conflict-secondary";
        final String dynamicPartyName = expectedDynamicPartyName(partyIdentifier);
        try {
            final Party dynamicParty = provider.createOrUpdateParty(
                    partyIdentifier, AP_PARTY_ID_TYPE, "https://reload.example.test/msh", "rsa");
            final Identifier secondaryIdentifier = new Identifier();
            secondaryIdentifier.setPartyId(secondaryPartyIdentifier);
            secondaryIdentifier.setPartyIdType(dynamicParty.getIdentifiers().getFirst().getPartyIdType());
            dynamicParty.getIdentifiers().add(secondaryIdentifier);
            provider.persistAndSignal(dynamicParty);

            final PModeArchiveInfo activePmode = pModeService.getCurrentPMode();
            final byte[] originalPmode = pModeService.getPModeFile(activePmode.getId());
            final List<Map<String, Object>> dynamicRowsBefore = readPartyRows("test_domain1", dynamicPartyName);
            final String conflictingPmode = new String(originalPmode, StandardCharsets.UTF_8)
                    .replace("</parties>", """
                            <party name="reload_static_first" endpoint="https://first.example.test/msh" allowChunking="false">
                                <identifier partyId="reload-conflict-primary" partyIdType="partyTypeUrn"/>
                            </party>
                            <party name="reload_static_second" endpoint="https://second.example.test/msh" allowChunking="false">
                                <identifier partyId="reload-conflict-secondary" partyIdType="partyTypeUrn"/>
                            </party></parties>
                            """);
            final ConfigurationException error = assertThrows(ConfigurationException.class,
                    () -> pModeService.updatePModeFile(conflictingPmode.getBytes(StandardCharsets.UTF_8),
                            "Reject persisted identifiers resolving to different static parties"));
            LOG.info("PMode reload rejected conflicting persisted dynamic identifiers", error);
            assertTrue(error.getMessage().contains("persisted identifiers resolve to different parties"));

            assertAll("Rejected upload must preserve both persisted and in-memory PMode",
                    () -> assertEquals(activePmode.getId(), pModeService.getCurrentPMode().getId()),
                    () -> assertArrayEquals(originalPmode, pModeService.getPModeFile(activePmode.getId())),
                    () -> assertEquals(dynamicRowsBefore, readPartyRows("test_domain1", dynamicPartyName)),
                    () -> assertNotNull(provider.getPartyByName(dynamicPartyName), "Original dynamic party must remain in memory"),
                    () -> assertNull(provider.getPartyByName("reload_static_first"), "Rejected static party must not remain in memory"),
                    () -> assertNull(provider.getPartyByName("reload_static_second"), "Rejected static party must not remain in memory"));
        } finally {
            provider.removePartiesAndPersist(List.of(dynamicPartyName));
        }
    }

    @Test
    public void duplicatePersistedDynamicPartiesAreRejectedBeforePmodeReplacement() throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final DynamicDiscoveryPModeProvider provider =
                (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        final String firstIdentifier = "reload-first-dynamic";
        final String secondIdentifier = "reload-second-dynamic";
        final String firstName = expectedDynamicPartyName(firstIdentifier);
        final String secondName = expectedDynamicPartyName(secondIdentifier);
        try {
            final Party first = provider.createOrUpdateParty(firstIdentifier, AP_PARTY_ID_TYPE,
                    "https://first.example.test/msh", "rsa");
            provider.persistAndSignal(first);
            final Party second = provider.createOrUpdateParty(secondIdentifier, AP_PARTY_ID_TYPE,
                    "https://second.example.test/msh", "rsa");
            // Model historical conflicting data through the existing persistence service,
            // as in the neighboring persisted-identifiers reload test; do not insert DAO graphs.
            final Identifier duplicateIdentifier = new Identifier();
            duplicateIdentifier.setPartyId(firstIdentifier);
            duplicateIdentifier.setPartyIdType(first.getIdentifiers().getFirst().getPartyIdType());
            second.getIdentifiers().add(duplicateIdentifier);
            provider.persistAndSignal(second);
            final PModeArchiveInfo activePmode = pModeService.getCurrentPMode();
            final byte[] originalPmode = pModeService.getPModeFile(activePmode.getId());
            final List<Map<String, Object>> firstRows = readPartyRows("test_domain1", firstName);
            final List<Map<String, Object>> secondRows = readPartyRows("test_domain1", secondName);
            final List<StoreEntry> certificates = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

            final ConfigurationException error = assertThrows(ConfigurationException.class,
                    () -> pModeService.updatePModeFile(originalPmode, "Reject duplicate persisted dynamic parties"));
            LOG.info("Reload rejected two persisted dynamic parties sharing PartyId/type; checking database and memory", error);
            assertTrue(error.getMessage().contains(firstName));
            assertTrue(error.getMessage().contains(secondName));
            assertAll("Reject before replacing the active PMode or any persisted dynamic party",
                    () -> assertEquals(activePmode.getId(), pModeService.getCurrentPMode().getId()),
                    () -> assertArrayEquals(originalPmode, pModeService.getPModeFile(activePmode.getId())),
                    () -> assertEquals(firstRows, readPartyRows("test_domain1", firstName)),
                    () -> assertEquals(secondRows, readPartyRows("test_domain1", secondName)),
                    () -> assertSame(first, provider.getPartyByName(firstName)),
                    () -> assertSame(second, provider.getPartyByName(secondName)),
                    () -> assertEquals(certificates, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN)));
        } finally {
            provider.removePartiesAndPersist(List.of(firstName, secondName));
        }
    }

    @Test
    public void missingSecurityProfileIsMappedToEbmsErrorBeforeCertificateWrite() throws Exception {
        final String missingProfile = "missing-ddc-test-profile";
        final String finalRecipient = "0208:2004";
        String lookupCacheKey = null;
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);
            final UserMessage userMessage = buildUserMessage(finalRecipient);
            final DynamicDiscoveryPModeProvider provider =
                    AopTestUtils.getUltimateTargetObject(multiDomainPModeProvider.getCurrentPModeProvider());
            lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(userMessage,
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            provider.lookupAndUpdateConfigurationForToPartyId(lookupCacheKey,
                    userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            final Party receiverParty = provider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(receiverParty);
            assertTrue(receiverParty.isDynamic());
            assertNull(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(missingProfile));
            final String originalProfile = receiverParty.getSecurityProfile();
            final MessageExchangeConfiguration exchange = new MessageExchangeConfiguration("", "blue_gw",
                    receiverParty.getName(), "testService", "tc1Action", "pushTestcase1tc1Action");
            final List<StoreEntry> originalEntries = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            assertNotNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                    lookupCacheKey), "The first lookup must populate the SMP metadata cache");
            final int lookupCountBeforeMissingProfile = getLookupCounter(finalRecipient);
            try {
                // Simulate a profile reference whose configuration is no longer available.
                receiverParty.setSecurityProfile(missingProfile);
                final EbMS3Exception verificationError = assertThrows(EbMS3Exception.class,
                        () -> provider.verifyIfReceiverPublicCertificateIsInTheTruststore(userMessage, exchange));
                assertMissingProfileError(verificationError, missingProfile);

                // A new FINAL_RECIPIENT submission reuses the cached SMP result. Profile resolution
                // must fail before discovery can restore configuration or write certificates.
                final UserMessage subsequentMessage = buildUserMessage(finalRecipient);
                final EbMS3Exception discoveryError = assertThrows(EbMS3Exception.class,
                        () -> multiDomainPModeProvider.findUserMessageExchangeContext(subsequentMessage,
                                MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
                assertMissingProfileError(discoveryError, missingProfile);
                assertEquals(lookupCountBeforeMissingProfile, getLookupCounter(finalRecipient),
                        "The missing profile must be detected while checking the cached SMP result");
                assertEquals(missingProfile, receiverParty.getSecurityProfile(),
                        "Discovery must reject the missing profile before replacing the party configuration");
                assertEquals(originalEntries, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN),
                        "Missing profile must be rejected before any certificate write");
            } finally {
                receiverParty.setSecurityProfile(originalProfile);
            }
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            if (lookupCacheKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT,
                        lookupCacheKey);
            }
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    private void assertMissingProfileError(EbMS3Exception error, String missingProfile) {
        LOG.info("Expected missing security profile [{}] to be mapped to EBMS:0010", missingProfile, error);
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, error.getEbMS3ErrorCode());
        assertEquals("No security configuration found", error.getMessage());
        final SecurityProfileException cause = assertInstanceOf(SecurityProfileException.class, error.getCause());
        assertEquals("[DOM_013]:Security Profile configuration was not found for security profile: " + missingProfile, cause.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"receiver", "leg", "legSecurity"})
    public void sendingProfileRejectsMissingPmodeConfiguration(String missingConfiguration) throws Exception {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final Party receiver = multiDomainPModeProvider.getPartyByName("blue_gw");
        final LegConfiguration leg = multiDomainPModeProvider.getLegConfigurationByName("pushTestcase1tc1Action");
        final String originalProfile = receiver.getSecurityProfile();
        final Security originalSecurity = leg.getSecurity();
        try {
            receiver.setSecurityProfile(null);
            if ("legSecurity".equals(missingConfiguration)) {
                leg.setSecurity(null);
            }
            final SecurityProfileException error = assertThrows(SecurityProfileException.class,
                    () -> securityProfileProvider.getSecurityProfileConfigurationForSending(
                            "leg".equals(missingConfiguration) ? null : leg,
                            "receiver".equals(missingConfiguration) ? null : receiver));
            LOG.info("Expected missing PMode configuration [{}] to produce a security-profile error", missingConfiguration, error);
            assertTrue(error.getMessage().contains("receiver".equals(missingConfiguration) ? "Receiver party" : "PMode leg"));
        } finally {
            receiver.setSecurityProfile(originalProfile);
            leg.setSecurity(originalSecurity);
        }
    }

    @ParameterizedTest
    @CsvSource({"false,SIGN", "true,SIGN", "true,ENCRYPT"})
    public void cachedProfileCertificatesAreCheckedByPurpose(boolean removeRequiredCertificate,
                                                              CertificatePurpose certificatePurpose) throws Exception {
        final String finalRecipient = "0208:2005";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        String lookupCacheKey = null;
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertFalse(configuration.isLegacyConfiguration());
            assertTrue(configuration.isEncryptionEnabled());
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate signatureCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Signature");
            final X509Certificate encryptionCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            assertNotNull(signatureCertificate);
            assertNotNull(encryptionCertificate);
            assertNotEquals(signatureCertificate, encryptionCertificate);
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);

            final DynamicDiscoveryPModeProvider provider = AopTestUtils.getUltimateTargetObject(multiDomainPModeProvider.getCurrentPModeProvider());
            final UserMessage userMessage = buildUserMessage(finalRecipient);
            lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            provider.lookupAndUpdateConfigurationForToPartyId(lookupCacheKey, userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            final Party receiverParty = provider.getPartyByName(expectedDynamicPartyName(PARTY_NAME_20));
            assertNotNull(receiverParty);
            assertEquals("rsa", receiverParty.getSecurityProfile());
            final String signAlias = securityProfileService.getCertificateAliasForPurpose(receiverParty.getName(), configuration, CertificatePurpose.SIGN);
            final String encryptAlias = securityProfileService.getCertificateAliasForPurpose(receiverParty.getName(), configuration, CertificatePurpose.ENCRYPT);
            assertEquals(signatureCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias));
            assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, receiverParty.getName()));

            if (removeRequiredCertificate) {
                final String requiredAlias = securityProfileService.getCertificateAliasForPurpose(receiverParty.getName(), configuration, certificatePurpose);
                multiDomainCertificateProvider.removeCertificateFromTrustStore(DOMAIN, requiredAlias);
                multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, signatureCertificate, receiverParty.getName(), true);
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, requiredAlias));
            }
            final List<StoreEntry> entriesBeforeChecks = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final UserMessage cachedMessage = buildUserMessage(finalRecipient);
            final DynamicDiscoveryCheckResult cachedResult = provider.checkIfDynamicDiscoveryShouldBePerformed(cachedMessage,
                    provider.findDynamicCandidateProcesses(cachedMessage, ProcessingType.PUSH, MSHRole.SENDING),
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertNotNull(cachedResult.getEndpointInfo(), "Must exercise cached metadata, not a cache miss");
            assertNotNull(cachedResult.getPmodeReceiverParty());
            final MessageExchangeConfiguration exchange = new MessageExchangeConfiguration("", "blue_gw",
                    receiverParty.getName(), "testService", "tc1Action", "pushTestcase1tc1Action");
            assertAll("Both DDC certificate checks must use profile/purpose aliases",
                    () -> assertEquals(removeRequiredCertificate, cachedResult.isPerformDynamicDiscovery(),
                            "Only missing required profile certificates should trigger local restoration"),
                    () -> {
                        if (removeRequiredCertificate) {
                            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                                    () -> provider.verifyIfReceiverPublicCertificateIsInTheTruststore(userMessage, exchange));
                            LOG.info("Expected rejection of missing [{}] certificate for dynamic receiver [{}]", certificatePurpose, receiverParty.getName(), error);
                            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, error.getEbMS3ErrorCode());
                            assertEquals(userMessage.getMessageId(), error.getRefToMessageId());
                        } else {
                            assertDoesNotThrow(() -> provider.verifyIfReceiverPublicCertificateIsInTheTruststore(userMessage, exchange));
                        }
                    },
                    () -> assertEquals(entriesBeforeChecks, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN),
                            "Availability checks must not write certificates"));

            final DynamicDiscoveryLookupEntity lookupBeforeResolution = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookupBeforeResolution);
            final Date discoveryTimeBeforeResolution = lookupBeforeResolution.getDynamicDiscoveryTime();
            final MessageExchangeConfiguration resolvedExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    cachedMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertEquals(receiverParty.getName(), resolvedExchange.getReceiverParty());
            assertEquals(PARTY_NAME_20, cachedMessage.getPartyInfo().getTo().getToPartyId().getValue());
            assertEquals(AP_PARTY_ID_TYPE, cachedMessage.getPartyInfo().getTo().getToPartyId().getType());
            assertEquals(signatureCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias));
            assertEquals(encryptionCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias));
            assertEquals(1, getLookupCounter(finalRecipient), "Reuse or local restoration must not require another SMP call");
            if (!removeRequiredCertificate) {
                assertEquals(discoveryTimeBeforeResolution, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getDynamicDiscoveryTime(),
                        "Complete profile aliases must not trigger another registration");
                assertEquals(entriesBeforeChecks, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            }
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            if (lookupCacheKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey);
            }
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    /** Uses the real static-party validator and truststore; only the per-call security flags vary. */
    @ParameterizedTest
    @CsvSource({
            "true,true,true",
            "true,true,false",
            "true,false,true",
            "true,false,false",
            "false,true,true",
            "false,true,false",
            "false,false,false"
    })
    public void legacyStaticCertificateComparisonUsesEnabledPurposes(boolean signatureEnabled,
            boolean encryptionEnabled, boolean sameCertificate) throws Exception {
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            final SecurityProfileConfiguration configuration = securityProfileProvider
                    .getSecurityProfileConfigurationWithRSAAsDefault(null).copy()
                    .signatureEnabled(signatureEnabled).encryptionEnabled(encryptionEnabled);
            assertTrue(configuration.isLegacyConfiguration());
            final Party staticParty = multiDomainPModeProvider.getPartyByName("blue_gw");
            assertFalse(staticParty.isDynamic());
            final String signAlias = securityProfileService.getCertificateAliasForPurpose(staticParty.getName(), configuration, CertificatePurpose.SIGN);
            assertEquals(signAlias, securityProfileService.getCertificateAliasForPurpose(staticParty.getName(), configuration, CertificatePurpose.ENCRYPT));
            final X509Certificate staticCertificate = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias);
            final X509Certificate differentCertificate = certificateResolver.getSignatureCertificate(
                    participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates());
            assertNotNull(staticCertificate);
            assertNotNull(differentCertificate);
            assertNotEquals(staticCertificate, differentCertificate);
            final X509Certificate discoveredCertificate = sameCertificate ? staticCertificate : differentCertificate;
            final EndpointInfo endpoint = new EndpointInfo(TRANSPORT_PROFILE, staticParty.getEndpoint(),
                    Map.of("http://www.w3.org/2002/03/xkms#Signature", discoveredCertificate));
            final PartyEndpointInfo partyEndpoint = new PartyEndpointInfo(staticParty.getName(), discoveredCertificate,
                    staticParty.getEndpoint(), null);
            final List<StoreEntry> originalCertificates = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final String messageId = "legacy-static-comparison-" + UUID.randomUUID() + "@domibus.eu";

            if (sameCertificate || (!signatureEnabled && !encryptionEnabled)) {
                assertDoesNotThrow(() -> endpointValidator.validateStaticReceiver(staticParty, endpoint, partyEndpoint,
                        configuration, messageId));
            } else {
                final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                        () -> endpointValidator.validateStaticReceiver(staticParty, endpoint, partyEndpoint, configuration, messageId));
                LOG.info("Expected legacy static certificate mismatch with signature [{}] and encryption [{}]", signatureEnabled, encryptionEnabled, error);
                assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, error.getEbMS3ErrorCode());
                assertEquals(messageId, error.getRefToMessageId());
                assertEquals(1, StringUtils.countMatches(error.getMessage(), "certificate differs or is missing"),
                        "The shared legacy certificate must be compared once, not once per purpose");
                assertTrue(error.getMessage().contains((signatureEnabled ? "SIGN" : "ENCRYPT") + " certificate"));
            }
            assertEquals(originalCertificates, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
        }
    }

    /**
     * A FINAL_RECIPIENT result that resolves to a static party is accepted only when the certificates
     * required by the sending profile match the static ones; a difference is rejected before any PMode,
     * lookup or truststore change. The URL published in SMP is not compared with the static URL
     * (EDELIVERY-17741): an accepted message is sent to the SMP URL even when the static party defines another.
     * Columns: cached SMP result, same URL, same SIGN certificate, same ENCRYPT certificate, SIGN alias
     * present, ENCRYPT alias present, expected outcome (ACCEPTED or the certificate purpose reported).
     */
    @ParameterizedTest
    @CsvSource({
            "false,true,true,true,true,true,ACCEPTED",
            "true,true,true,true,true,true,ACCEPTED",
            // A different URL alone is accepted; the certificates decide.
            "false,false,true,true,true,true,ACCEPTED",
            "true,false,true,true,true,true,ACCEPTED",
            "false,true,false,true,true,true,SIGN",
            "true,true,false,true,true,true,SIGN",
            "false,true,true,false,true,true,ENCRYPT",
            "true,true,true,false,true,true,ENCRYPT",
            "false,true,true,true,false,true,SIGN",
            "true,true,true,true,false,true,SIGN",
            "false,true,true,true,true,false,ENCRYPT",
            "true,true,true,true,true,false,ENCRYPT",
            // A different URL with different certificates is rejected for the certificates only.
            "false,false,false,false,true,true,SIGN",
            "true,false,false,false,true,true,SIGN"
    })
    public void staticFinalRecipientMustMatchBeforeConfigurationChanges(boolean cachedEndpoint,
            boolean sameUrl, boolean sameSignature, boolean sameEncryption,
            boolean signaturePresent, boolean encryptionPresent, String expectedDifference) throws Exception {
        final String finalRecipient = "0208:2006";
        final String staticPartyName = "static_twenty";
        final String discoveredUrl = DynamicDiscoveryFactoryTest.getAccessPointUrl(PARTY_NAME_20);
        final String staticUrl = sameUrl ? discoveredUrl : "http://static.example.test/other-msh";
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        String lookupCacheKey = null;
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("</parties>", "<party name=\"" + staticPartyName + "\" endpoint=\"" + staticUrl + "\" allowChunking=\"false\">"
                            + "<identifier partyId=\"" + PARTY_NAME_20 + "\" partyIdType=\"partyTypeUrn\"/>"
                            + "</party></parties>"));
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertFalse(configuration.isLegacyConfiguration());
            assertTrue(configuration.isSignatureEnabled());
            assertTrue(configuration.isEncryptionEnabled());
            final Map<String, X509Certificate> certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            final X509Certificate discoveredSign = certificates.get("http://www.w3.org/2002/03/xkms#Signature");
            final X509Certificate discoveredEncrypt = certificates.get("http://www.w3.org/2002/03/xkms#Encryption");
            final X509Certificate differentCertificate = multiDomainCertificateProvider.getCertificateFromKeystore(DOMAIN, "blue_gw");
            assertNotNull(discoveredSign);
            assertNotNull(discoveredEncrypt);
            assertNotEquals(discoveredSign, discoveredEncrypt,
                    "Static comparison must exercise separate SIGN and ENCRYPT certificates");
            assertFalse(Arrays.equals(discoveredSign.getPublicKey().getEncoded(), discoveredEncrypt.getPublicKey().getEncoded()),
                    "Separate certificate purposes must use different public keys in this fixture");
            assertNotNull(differentCertificate);
            assertNotEquals(discoveredSign, differentCertificate);
            assertNotEquals(discoveredEncrypt, differentCertificate);
            final String signAlias = securityProfileService.getCertificateAliasForPurpose(staticPartyName, configuration, CertificatePurpose.SIGN);
            final String encryptAlias = securityProfileService.getCertificateAliasForPurpose(staticPartyName, configuration, CertificatePurpose.ENCRYPT);
            if (signaturePresent) {
                multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sameSignature ? discoveredSign : differentCertificate, signAlias, true);
            }
            if (encryptionPresent) {
                multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, sameEncryption ? discoveredEncrypt : differentCertificate, encryptAlias, true);
            }
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificates);
            final DynamicDiscoveryPModeProvider provider = AopTestUtils.getUltimateTargetObject(multiDomainPModeProvider.getCurrentPModeProvider());
            final Party staticParty = provider.getPartyByName(staticPartyName);
            assertNotNull(staticParty);
            final long staticPartyId = staticParty.getEntityId();
            final List<Map<String, Object>> originalPartyRows = readPartyRows("test_domain1", staticPartyName);
            final List<StoreEntry> originalCertificates = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            assertFalse(isPartyPresentInTheResponderParties(staticPartyName));
            final UserMessage userMessage = buildUserMessage(finalRecipient);
            userMessage.setMessageId("static-comparison-" + UUID.randomUUID() + "@domibus.eu");
            lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            if (cachedEndpoint) {
                provider.performSmpLookup(lookupCacheKey, userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
                assertNotNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey));
            }

            EbMS3Exception resolutionError = null;
            MessageExchangeConfiguration exchange = null;
            try {
                exchange = multiDomainPModeProvider.findUserMessageExchangeContext(userMessage,
                        MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            } catch (EbMS3Exception error) {
                LOG.info("Static FINAL_RECIPIENT comparison result for difference [{}], cached [{}]", expectedDifference, cachedEndpoint, error);
                resolutionError = error;
            }
            final EbMS3Exception capturedError = resolutionError;
            if ("ACCEPTED".equals(expectedDifference)) {
                assertNull(capturedError);
                assertNotNull(exchange);
                assertEquals(staticPartyName, exchange.getReceiverParty());
                assertEquals(PARTY_NAME_20, userMessage.getPartyInfo().getTo().getToPartyId().getValue());
                assertEquals(AP_PARTY_ID_TYPE, userMessage.getPartyInfo().getTo().getToPartyId().getType());
                // The message is sent to the URL published in SMP, also when the static party defines another one.
                final DynamicDiscoveryLookupEntity acceptedLookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
                assertNotNull(acceptedLookup);
                assertEquals(discoveredUrl, acceptedLookup.getFinalRecipientUrl());
                assertEquals(discoveredUrl, pModeService.getReceiverPartyEndpoint(staticPartyName, staticUrl, false,
                        buildUserMessage(finalRecipient), DynamicDiscoveryValueSource.FINAL_RECIPIENT));
            } else {
                assertAll("Reject static conflicts before mutations",
                        () -> {
                            assertNotNull(capturedError, "Static/SMP certificate difference must reject, not send with static or discovered data");
                            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0010, capturedError.getEbMS3ErrorCode());
                            assertEquals(userMessage.getMessageId(), capturedError.getRefToMessageId());
                            assertTrue(capturedError.getMessage().contains(expectedDifference), "Report the differing certificate purpose");
                            assertFalse(capturedError.getMessage().contains("URL"), "The URL is not compared, so it must not be reported");
                        },
                        () -> assertFalse(isPartyPresentInTheResponderParties(staticPartyName), "Rejection must not associate the static party"),
                        () -> assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient), "Rejection must not persist a destination lookup"),
                        () -> assertEquals(originalCertificates, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN), "Rejection must preserve all certificate aliases"));
            }
            assertStaticParty(staticPartyId, staticPartyName, staticUrl, List.of(PARTY_NAME_20));
            assertEquals(originalPartyRows, readPartyRows("test_domain1", staticPartyName));
            assertEquals(originalCertificates, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            assertEquals(1, getLookupCounter(finalRecipient));
        } finally {
            participantConfigurations.remove(finalRecipient);
            lookupCounter.remove(finalRecipient);
            domainContextProvider.setCurrentDomain(DOMAIN);
            if (lookupCacheKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey);
            }
            try {
                deleteAllFinalRecipients();
            } finally {
                domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            }
        }
    }

    protected void assertPartyIsConfiguredInPmode(String expectedGatewayParty) {
        //assert that the party is in the Pmode parties list
        final Party partyByName = multiDomainPModeProvider.getPartyByName(expectedGatewayParty);
        assertNotNull(partyByName);
        assertEquals(expectedGatewayParty, partyByName.getName());

        //assert that the party is present in the responder parties
        final List<Process> allProcesses = multiDomainPModeProvider.findAllProcesses();
        for (Process allProcess : allProcesses) {
            assertTrue(allProcess.getResponderParties().stream().anyMatch(party -> party.getName().equals(expectedGatewayParty)));
        }
    }

    @Test
    public void lookupAndUpdateConfigurationForPartyToId() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        certificateTestUtils.resetTruststore(KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12, KEYSTORES_GATEWAY_TRUSTSTORE_DYN_DISC_PKCS12_PASSWORD);

        //clean up
        cleanBeforeLookup();

        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(FINAL_RECIPIENT1).getPartyName();
        LOG.info("---first lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT1, finalRecipient1PartyName);
        //we expect the party and the certificate are added
        doLookupForFinalRecipient(FINAL_RECIPIENT1, finalRecipient1PartyName, 3, 2, 1, 1);

        //we expect that one entry is added in the database for the first lookup
        final DynamicDiscoveryLookupEntity finalRecipient1PartyEntityFirstLookup = dynamicDiscoveryLookupDao.findByFinalRecipient(FINAL_RECIPIENT1);
        assertNotNull(finalRecipient1PartyEntityFirstLookup);
        assertEquals(PARTY_NAME1, finalRecipient1PartyEntityFirstLookup.getCn());
        final Date dynamicDiscoveryTimeFirstLookup = finalRecipient1PartyEntityFirstLookup.getDynamicDiscoveryTime();
        assertNotNull(dynamicDiscoveryTimeFirstLookup);
        assertNotNull(finalRecipient1PartyEntityFirstLookup.getFingerprint());
        assertNotNull(finalRecipient1PartyEntityFirstLookup.getSubject());
        assertNotNull(finalRecipient1PartyEntityFirstLookup.getSerial());

        try {
            //sleep 100 milliseconds so that the second DDC lookup time is after the first lookup
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException("Error sleeping thread", e);
        }

        LOG.info("---second lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT1, finalRecipient1PartyName);
        //we expect that no new certificates are added in the truststore and no new parties are added in the Pmode
        doLookupForFinalRecipient(FINAL_RECIPIENT1, finalRecipient1PartyName, 3, 2, 1, 1);

        //we expect that the DDC lookup time was updated
        final DynamicDiscoveryLookupEntity finalRecipient1PartyEntitySecondLookup = dynamicDiscoveryLookupDao.findByFinalRecipient(FINAL_RECIPIENT1);
        assertNotNull(finalRecipient1PartyEntitySecondLookup);
        assertEquals(PARTY_NAME1, finalRecipient1PartyEntitySecondLookup.getCn());
        final Date dynamicDiscoveryTimeSecondLookup = finalRecipient1PartyEntitySecondLookup.getDynamicDiscoveryTime();
        assertNotNull(dynamicDiscoveryTimeSecondLookup);

        LOG.debug("first lookup [{}], second lookup [{}]", dynamicDiscoveryTimeFirstLookup, dynamicDiscoveryTimeSecondLookup);
        //we expect that the DDC lookup time was updated
        assertTrue(dynamicDiscoveryTimeSecondLookup.compareTo(dynamicDiscoveryTimeFirstLookup) > 0);

        final String finalRecipient2PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(FINAL_RECIPIENT2).getPartyName();
        LOG.info("---first lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT2, finalRecipient2PartyName);
        //FINAL_RECIPIENT1 is associated with PARTY_NAME1 which was already added in the previous lookup, we expect that no new certificates are added in the truststore and no new parties are added in the PMode
        //we expect the URL for FINAL_RECIPIENT2 is saved in the database
        doLookupForFinalRecipient(FINAL_RECIPIENT2, finalRecipient2PartyName, 3, 2, 1, 2);

        final String finalRecipient3PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(FINAL_RECIPIENT3).getPartyName();
        LOG.info("---first lookup for final recipient [{}] and party [{}]", FINAL_RECIPIENT3, finalRecipient3PartyName);
        //we expect the party and the certificate are added
        //we expect the URL for FINAL_RECIPIENT2 is saved in the database
        doLookupForFinalRecipient(FINAL_RECIPIENT3, finalRecipient3PartyName, 4, 3, 2, 3);
    }

    @Test
    public void lookupAndUpdateConfigurationForToPartyIdWithMultipleThreads() throws XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        //before starting the test we verify the initial setup
        //we have the blue_gw and red_gw already present in the truststore
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(2);
        //the blue_gw party is present already in the Pmode
        dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheListOfPartiesFromPmode(1, "blue_gw");

        int numberOfThreads = 10;

        //we create the final recipient name, party name and the party Access Point X509 certificate
        for (int index = 0; index < numberOfThreads; index++) {

            final String finalRecipient = String.format(FINAL_RECIPIENT_MULTIPLE_THREADS_FORMAT, index);
            final String partyName = String.format(PARTY_NAME_MULTIPLE_THREADS_FORMAT, index);
            //we create the certificate for the party Access Point associated to the final recipient
            final Long certificateSerialNumber = Long.valueOf(String.format(PARTY_NAME_MULTIPLE_THREADS_CERTIFICATE_SERIAL_NUMBER_FORMAT, index));
            final X509Certificate partyCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(certificateSerialNumber), "CN=" + partyName + ",OU=Domibus,O=eDelivery,C=EU");

            //we add the configuration so that the final recipient can be lookup up and Endpoint is returned(simulating the lookup in SMP)
            DynamicDiscoveryServicePEPPOLConfigurationMockup.addParticipantConfiguration(
                    finalRecipient,
                    partyName,
                    "peppol-transport-as4-v2_0",
                    new SMPProcessIdentifier("bdx:noprocess", "tc1"),
                    partyCertificate
            );
        }

        LOG.info("Starting [{}] threads", numberOfThreads);
        List<Thread> threads = new ArrayList<>();
        //we start all threads
        for (int index = 0; index < numberOfThreads; index++) {
            final String finalRecipient = String.format(FINAL_RECIPIENT_MULTIPLE_THREADS_FORMAT, index);
            final String partyName = String.format(PARTY_NAME_MULTIPLE_THREADS_FORMAT, index);

            LOG.info("---lookup for final recipient [{}] and party [{}]", finalRecipient, partyName);

            final Thread thread = new Thread(() -> {
                try {
                    final long millisecondsToSleep = RandomUtils.nextLong(100, 500);
                    //simulate the business logic executed
                    LOG.info("Sleeping for [{}] milliseconds", millisecondsToSleep);
                    try {
                        Thread.sleep(millisecondsToSleep);
                    } catch (InterruptedException e) {
                        LOG.error("Error sleeping");
                        throw new RuntimeException(e);
                    }
                    //perform lookup
                    doLookupForFinalRecipient(finalRecipient);
                } catch (EbMS3Exception e) {
                    LOG.error("Error while looking up for final recipient [{}]", finalRecipient);
                    throw new RuntimeException(e);
                }
            });
            thread.start();
            threads.add(thread);
        }

        LOG.info("Waiting for threads to finish");
        //we wait for all threads to finish
        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                LOG.error("Error joining thread [{}]", thread);
                throw new RuntimeException(e);
            }
        }

        //we expect 12 certificates in the truststore: we have 2 initial certificates in the truststore(blue_gw and red_gw) + we do 10 unique lookups
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(2 + numberOfThreads);

        for (int index = 0; index < numberOfThreads; index++) {
            final String finalRecipient = String.format(FINAL_RECIPIENT_MULTIPLE_THREADS_FORMAT, index);
            final String partyName = String.format(PARTY_NAME_MULTIPLE_THREADS_FORMAT, index);

            //we expect 21 parties in the Pmode list(equal to the number of unique lookups + 1(the initial blue_gw party)) and 20 in the responder parties for the unique lookups
            dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheListOfPartiesFromPmode(numberOfThreads + 1, expectedDynamicPartyName(partyName));
            dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheResponderPartiesForAllProcesses(numberOfThreads, expectedDynamicPartyName(partyName));

            //we verify if the final recipient was added in the database
            dynamicDiscoveryAssertionUtil.verifyThatDynamicDiscoveryLookupWasAddedInTheDatabase(numberOfThreads, finalRecipient, partyName);
        }
    }

    @Test
    public void dynamicDiscoveryInSMPTriggeredOnce_secondTimeConfigurationIsLoadedFromCache() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

//        setUpLoggetForTesting();

        //clean up
        cleanBeforeLookup();

        final String finalRecipient1 = FINAL_RECIPIENT1;
        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(finalRecipient1).getPartyName();
        final UserMessage userMessage = buildUserMessage(finalRecipient1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        final DynamicDiscoveryLookupEntity dynamicDiscoveryLookupEntity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1);
        assertNotNull(dynamicDiscoveryLookupEntity);
        final Date firstDynamicDiscoveryTime = dynamicDiscoveryLookupEntity.getDynamicDiscoveryTime();

        try {
            //sleep 100 milliseconds so that the second DDC lookup time should be after the first lookup
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException("Error sleeping thread", e);
        }

        //it should take the responder party details from the cache; to verify if dynamic discovery lookup in SMP is triggered again, we check the dynamic discovery time of the final recipient entity; if the dynamic discovery time is not changed,
        //it means that the SMP lookup was not performed; as a reminder, each time an SMP lookup is done for a final recipient, we update the dynamic discovery time of the final recipient entity)
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //verify that the dynamic discovery was not triggered again
        dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1).getDynamicDiscoveryTime();

        final Date dynamicDiscoveryTimeLatest = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1).getDynamicDiscoveryTime();
        assertEquals(firstDynamicDiscoveryTime, dynamicDiscoveryTimeLatest);

//        Mockito.verify(mockAppender, Mockito.atLeastOnce()).doAppend(logCaptor.capture());
//        List<ILoggingEvent> loggingEvents = logCaptor.getAllValues();
//        assertTrue(loggingEvents.stream().anyMatch(event -> event.getMessage().contains("Checking public certificate for dynamic receiver party")));
    }

    @Test
    public void dynamicDiscoveryInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final String finalRecipient1 = FINAL_RECIPIENT1;
        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(finalRecipient1).getPartyName();
        final UserMessage userMessage = buildUserMessage(finalRecipient1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        final DynamicDiscoveryLookupEntity dynamicDiscoveryLookupEntity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1);
        assertNotNull(dynamicDiscoveryLookupEntity);
        final Date firstDynamicDiscoveryTime = dynamicDiscoveryLookupEntity.getDynamicDiscoveryTime();

        //refresh the PMode so that the receiver party is removed from the PMode cache memory
        refreshPmode();

        try {
            //sleep 100 milliseconds so that the second DDC lookup time is after the first lookup
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException("Error sleeping thread", e);
        }

        //it should not trigger a dynamic discovery because the receiver party is not missing from the Pmode this time as it was persistet in the db the first time it was found;
        // to verify if dynamic discovery lookup in SMP is not triggered again, we check the dynamic discovery time of the final recipient entity; if the dynamic discovery time is changed,
        //it means that the SMP lookup was performed again; as a reminder, each time an SMP lookup is done for a final recipient, we update the dynamic discovery time of the final recipient entity)
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //verify that the dynamic discovery was triggered again
        final Date dynamicDiscoveryTimeLatest = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1).getDynamicDiscoveryTime();
        assertEquals(firstDynamicDiscoveryTime, dynamicDiscoveryTimeLatest);
    }

    @Test
    public void dynamicDiscoveryBasedOnPartyToInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain() throws EbMS3Exception, XmlProcessingException, IOException {
        doDynamicDiscoveryBasedOnPartyToInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain("domibus-dyn-disc-party");
    }

    @Test
    public void partyToLookupWithoutFinalRecipientPersistsDiscoveredUrl() throws Exception {
        capturePartyToLookupTestState();
        final String partyIdentifier = "step9-party-to-persistence";
        addParticipantConfiguration(partyIdentifier, partyIdentifier, "peppol-transport-as4-v2_0",
                PROCESS_IDENTIFIER, participantConfigurations.get(PARTY_NAME6).getCertificate());
        final UserMessage userMessage = buildUserMessage(null);
        setToPartyIdentifier(userMessage, partyIdentifier, AP_PARTY_ID_TYPE);
        final PartyRole receiverRole = new PartyRole();
        receiverRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
        userMessage.getPartyInfo().getTo().setToRole(receiverRole);
        final String lookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                userMessage, DynamicDiscoveryValueSource.PARTY_TO);

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(
                    userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

            final String discoveredUrl = participantConfigurations.get(partyIdentifier).getEndpoint().getAddress();
            final List<DynamicDiscoveryLookupEntity> lookupEntries = dynamicDiscoveryLookupDao.findAll();
            assertEquals(1, lookupEntries.size(), "PARTY_TO discovery must persist one destination lookup");

            final DynamicDiscoveryLookupEntity lookupEntry = lookupEntries.get(0);
            assertNull(lookupEntry.getFinalRecipientValue());
            assertEquals(DynamicDiscoveryValueSource.PARTY_TO, lookupEntry.getDynamicDiscoveryValueSource());
            assertEquals(lookupKey, lookupEntry.getLookupKey());
            assertEquals(expectedDynamicPartyName(partyIdentifier), lookupEntry.getPartyName());
            assertEquals(AP_PARTY_ID_TYPE, lookupEntry.getPartyType());
            assertEquals(discoveredUrl, lookupEntry.getFinalRecipientUrl());
            assertEquals(discoveredUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
            refreshPmode();
            assertEquals(discoveredUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey),
                    "PMode reload must preserve the persisted PARTY_TO URL");
        } finally {
            multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName(partyIdentifier)));
            deleteAllFinalRecipients();
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupKey);
            participantConfigurations.remove(partyIdentifier);
            lookupCounter.remove(partyIdentifier);
        }
    }

    @Test
    public void partyToEndpointCacheIsReusedOnlyForTheSameIdentifierAndType() throws Exception {
        capturePartyToLookupTestState();
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();

        final String partyIdentifier = PARTY_NAME6;
        final String firstPartyType = AP_PARTY_ID_TYPE;
        final String secondPartyType = AP_PARTY_ID_TYPE + ":different";
        final UserMessage firstMessage = buildUserMessage(null);
        setToPartyIdentifier(firstMessage, partyIdentifier, firstPartyType);
        final String firstLookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                firstMessage, DynamicDiscoveryValueSource.PARTY_TO);

        final UserMessage secondMessage = buildUserMessage(null);
        setToPartyIdentifier(secondMessage, partyIdentifier, secondPartyType);
        final String secondLookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                secondMessage, DynamicDiscoveryValueSource.PARTY_TO);

        assertEquals(firstLookupKey, dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                firstMessage, DynamicDiscoveryValueSource.PARTY_TO),
                "The same PARTY_TO request must have a stable cache key");
        assertNotEquals(firstLookupKey, secondLookupKey,
                "A PartyId with a different type must not reuse another type's SMP result");

        DynamicDiscoveryServicePEPPOLConfigurationMockup.resetLookupCounter(partyIdentifier);
        domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, firstLookupKey);
        domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, secondLookupKey);
        try {
            final SMPEndpoint expectedEndpoint = participantConfigurations.get(partyIdentifier).getEndpoint();
            final String action = firstMessage.getActionValue();
            final String service = firstMessage.getService().getValue();
            final String serviceType = firstMessage.getService().getType();

            assertEquals(expectedEndpoint.getAddress(), dynamicDiscoveryService.lookupInformation(
                    firstLookupKey, partyIdentifier, firstPartyType, action, service, serviceType).getAddress());
            assertEquals(expectedEndpoint.getAddress(), dynamicDiscoveryService.lookupInformation(
                    firstLookupKey, partyIdentifier, firstPartyType, action, service, serviceType).getAddress());
            assertEquals(1, DynamicDiscoveryServicePEPPOLConfigurationMockup.getLookupCounter(partyIdentifier),
                    "An identical PARTY_TO lookup must reuse its cached SMP endpoint");

            assertEquals(expectedEndpoint.getAddress(), dynamicDiscoveryService.lookupInformation(
                    secondLookupKey, partyIdentifier, secondPartyType, action, service, serviceType).getAddress());
            assertEquals(2, DynamicDiscoveryServicePEPPOLConfigurationMockup.getLookupCounter(partyIdentifier),
                    "A different PartyId type must cause an independent SMP lookup");
        } finally {
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, firstLookupKey);
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, secondLookupKey);
            lookupCounter.remove(partyIdentifier);
        }
    }

    private void capturePartyToLookupTestState() {
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
    }

    @Test
    public void partyToLookupKeySeparatesAllRequestInputsAndDomains() {
        final UserMessage first = buildUserMessage(null);
        setToPartyIdentifier(first, PARTY_NAME6, AP_PARTY_ID_TYPE);
        final String initialKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(first, DynamicDiscoveryValueSource.PARTY_TO);
        final Set<String> keys = new HashSet<>();
        keys.add(initialKey);

        final UserMessage otherIdentifier = buildUserMessage(null);
        setToPartyIdentifier(otherIdentifier, PARTY_NAME6 + "-other", AP_PARTY_ID_TYPE);
        assertTrue(keys.add(dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(otherIdentifier, DynamicDiscoveryValueSource.PARTY_TO)));
        final UserMessage otherAction = buildUserMessage(null);
        setToPartyIdentifier(otherAction, PARTY_NAME6, AP_PARTY_ID_TYPE);
        otherAction.getAction().setValue("other-action");
        assertTrue(keys.add(dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(otherAction, DynamicDiscoveryValueSource.PARTY_TO)));
        final UserMessage otherService = buildUserMessage(null);
        setToPartyIdentifier(otherService, PARTY_NAME6, AP_PARTY_ID_TYPE);
        otherService.getService().setValue("other-service");
        assertTrue(keys.add(dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(otherService, DynamicDiscoveryValueSource.PARTY_TO)));
        otherService.getService().setType("other-service-type");
        assertTrue(keys.add(dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(otherService, DynamicDiscoveryValueSource.PARTY_TO)));

        final Domain originalDomain = domainContextProvider.getCurrentDomain();
        try {
            domainContextProvider.setCurrentDomain(new Domain("red", "red"));
            assertTrue(keys.add(dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(first, DynamicDiscoveryValueSource.PARTY_TO)),
                    "The same lookup in another domain must have its own key");
        } finally {
            domainContextProvider.setCurrentDomain(originalDomain);
        }
        assertEquals(initialKey, dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(first, DynamicDiscoveryValueSource.PARTY_TO));
        assertEquals(64, initialKey.length());
    }

    private void setToPartyIdentifier(UserMessage userMessage, String partyIdentifier, String partyType) {
        final PartyId toPartyId = new PartyId();
        toPartyId.setValue(partyIdentifier);
        toPartyId.setType(partyType);
        userMessage.getPartyInfo().getTo().setToPartyId(toPartyId);
    }

    @Test
    void noPartyTo() throws Exception {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final UserMessage userMessage = buildUserMessage(null);
        userMessage.getPartyInfo().setTo(null);

        domainContextProvider.setCurrentDomain(DOMAIN);
        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();

        //do the lookup based on final recipient
        EbMS3Exception ebMS3Exception = assertThrows(EbMS3Exception.class, () -> dynamicDiscoveryPModeProvider.lookupAndUpdateConfigurationForToPartyId(getFinalRecipientCacheKey(null), userMessage, DynamicDiscoveryValueSource.PARTY_TO));

        assertEquals("Dynamic discovery process found and lookup source is set to [PARTY_TO] but PartyTo is missing.", ebMS3Exception.getMessage());

    }

    @Test
    void partyToMissingIdentifierIsMappedToEbmsErrorThroughExchangeResolution() throws Exception {
        capturePartyToLookupTestState();
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final UserMessage userMessage = buildUserMessage(null);
        userMessage.getPartyInfo().getTo().setToPartyId(null);
        final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);

        final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                () -> multiDomainPModeProvider.findUserMessageExchangeContext(userMessage,
                        MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
        LOG.info("PARTY_TO exchange resolution rejected the missing To PartyId", error);
        assertEquals(ErrorCode.EBMS_0010, error.getErrorCodeObject());
        assertEquals("Dynamic discovery process found and lookup source is set to [PARTY_TO] but PartyTo is missing.",
                error.getMessage());
        assertEquals(userMessage.getMessageId(), error.getRefToMessageId());
        assertEquals(countersBefore, lookupCounter, "Missing To PartyId must be rejected before SMP lookup");
    }

    private void doDynamicDiscoveryBasedOnPartyToInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain(String partyName) throws IOException, EbMS3Exception {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        // Reset the lookup counter for the party
        DynamicDiscoveryServicePEPPOLConfigurationMockup.resetLookupCounter(partyName);

        //when performing dynamic discovery based on PartyTo, the final recipient is not used; it can be present in the UserMessage but it is not used in the dynamic discovery lookup;
        final String finalRecipient1 = null;
        final UserMessage userMessage = buildUserMessage(finalRecipient1);
        final PartyId toPartyId = new PartyId();
        toPartyId.setValue(partyName);
        toPartyId.setType("urn:fdc:peppol.eu:2017:identifiers:ap");
        final PartyRole partyRole = new PartyRole();
        partyRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
        final To toParty = userMessage.getPartyInfo().getTo();
        toParty.setToRole(partyRole);
        toParty.setToPartyId(toPartyId);

        //it triggers dynamic discovery lookup in SMP because toParty cannot be found in the PMode
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

        //refresh the PMode so that the receiver party is removed from the PMode cache memory
        refreshPmode();

        try {
            //sleep 100 milliseconds so that the second DDC lookup time is after the first lookup
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException("Error sleeping thread", e);
        }

        //it should not trigger a dynamic discovery because the receiver party is not missing from the Pmode this time as it was persistet in the db the first time it was found;
        // to verify if dynamic discovery lookup in SMP is not triggered again, we check the counter
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));

        //verify that the dynamic discovery was triggered again (should be 2 invocations)
        assertEquals(1, DynamicDiscoveryServicePEPPOLConfigurationMockup.getLookupCounter(partyName));
    }

    @Test
    public void dynamicDiscoveryBasedOnPartyWithCNDifferentThanPartyNameToInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain() throws EbMS3Exception, XmlProcessingException, IOException {
        doDynamicDiscoveryBasedOnPartyToInSMPTriggeredOnce_clearPmode_secondTimeDynamicDiscoveryIsTriggeredAgain(PARTY_NAME7);
    }

    @ParameterizedTest
    @CsvSource({"PARTY_TO", "FINAL_RECIPIENT"})
    public void lookupNameOnlyCollisionPreservesStaticReceiver(DynamicDiscoveryValueSource source) throws Exception {
        final String staticPartyName = source == DynamicDiscoveryValueSource.PARTY_TO
                ? PARTY_NAME7 : "domibus-dyn-disc-party-with-different-cn";
        final String lookupValue = source == DynamicDiscoveryValueSource.PARTY_TO
                ? staticPartyName : "0208:step12-name-collision";
        // Fixed vector: SHA-256 of length-prefixed, lowercase PartyId and type; first 16 hex characters.
        final String expectedDynamicPartyName = source == DynamicDiscoveryValueSource.PARTY_TO
                ? "dyn_disc_domibus-dyn-disc-party-w_a5acfd6a876487d9"
                : "dyn_disc_domibus-dyn-disc-party-w_1b28df956981d568";
        final String originalStaticIdentifier = "static-seven";
        final String staticEndpoint = "http://static-seven.example.test/domibus/services/msh";
        String lookupKey = null;
        originalPmodeByDomain = captureCurrentPmodes(List.of(DOMAIN));
        originalDefaultTruststore = multiDomainCertificateProvider.getTrustStoreContent(DOMAIN);
        originalDefaultTruststore.setFileName("gateway_truststore.p12");
        originalRedPrivateKeyAlias = domibusPropertyProvider.getProperty(new Domain("red", "red"), DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS);

        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("</parties>", "<party name=\"" + staticPartyName + "\" endpoint=\"" + staticEndpoint + "\" allowChunking=\"false\">"
                            + "<identifier partyId=\"" + originalStaticIdentifier + "\" partyIdType=\"partyTypeUrn\"/>"
                            + "</party></parties>"));
            cleanBeforeLookup();

            final Party staticReceiver = multiDomainPModeProvider.getCurrentPModeProvider().getPartyByName(staticPartyName);
            assertNotNull(staticReceiver);
            final long staticPartyId = staticReceiver.getEntityId();
            final List<Map<String, Object>> staticPartyRows = readPartyRows("test_domain1", staticPartyName);
            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(originalStaticIdentifier));

            final X509Certificate discoveredCertificate = participantConfigurations.get(PARTY_NAME7).getCertificate();
            assertTrue(discoveredCertificate.getSubjectX500Principal().getName().contains("CN=domibus-dyn-disc-party-with-different-cn"));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticPartyName));
            assertFalse(isPartyPresentInTheResponderParties(staticPartyName),
                    "The unrelated static party must not initially belong to a dynamic responder process");
            if (source == DynamicDiscoveryValueSource.FINAL_RECIPIENT) {
                addParticipantConfiguration(lookupValue, staticPartyName, "peppol-transport-as4-v2_0",
                        PROCESS_IDENTIFIER, discoveredCertificate);
            }
            resetLookupCounter(lookupValue);

            final UserMessage discoveredMessage = source == DynamicDiscoveryValueSource.PARTY_TO
                    ? buildStaticUserMessage(null, "blue_gw", staticPartyName) : buildUserMessage(lookupValue);
            discoveredMessage.setMessageId("outgoing-name-collision-step12@domibus.eu");
            lookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(
                    discoveredMessage, source);
            final MessageExchangeConfiguration exchange = assertDoesNotThrow(
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(discoveredMessage, MSHRole.SENDING,
                            ProcessingType.PUSH, null, source),
                    "A name-only collision must resolve to a separately named dynamic party");
            assertEquals(1, getLookupCounter(lookupValue), "The outgoing flow must execute the SMP lookup");
            assertNotNull(exchange);
            assertEquals(expectedDynamicPartyName, exchange.getReceiverParty());
            final Party dynamicReceiver = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName);
            assertNotNull(dynamicReceiver);
            assertTrue(dynamicReceiver.isDynamic());
            assertEquals(1, dynamicReceiver.getIdentifiers().size());
            assertEquals(staticPartyName, dynamicReceiver.getIdentifiers().getFirst().getPartyId());
            assertEquals(AP_PARTY_ID_TYPE, dynamicReceiver.getIdentifiers().getFirst().getPartyIdType().getValue());
            assertEquals(staticPartyName, discoveredMessage.getPartyInfo().getTo().getToPartyId().getValue(),
                    "AS4 To must retain the resolved PartyId, independently of the internal name");
            assertEquals(AP_PARTY_ID_TYPE, discoveredMessage.getPartyInfo().getTo().getToPartyId().getType());
            final String discoveredUrl = participantConfigurations.get(lookupValue).getEndpoint().getAddress();
            assertEquals(discoveredUrl, dynamicReceiver.getEndpoint());
            assertTrue(isPartyPresentInTheResponderParties(expectedDynamicPartyName));
            assertNotNull(dynamicPartyDao.findDynamicParty(expectedDynamicPartyName));
            final DynamicDiscoveryLookupEntity lookup = source == DynamicDiscoveryValueSource.PARTY_TO
                    ? dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey)
                    : dynamicDiscoveryLookupDao.findByFinalRecipient(lookupValue);
            assertNotNull(lookup);
            assertEquals(expectedDynamicPartyName, lookup.getPartyName());
            assertEquals(discoveredUrl, dynamicDiscoveryLookupService.getEndpointURL(
                    discoveredMessage, expectedDynamicPartyName, source));
            final SecurityProfileConfiguration profile = securityProfileProvider.getSecurityProfileConfigurationForSending(
                    multiDomainPModeProvider.getLegConfigurationByName(exchange.getLeg()), dynamicReceiver);
            final String signatureAlias = securityProfileService.getCertificateAliasForPurpose(
                    expectedDynamicPartyName, profile, CertificatePurpose.SIGN);
            assertEquals(discoveredCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signatureAlias));
            if (profile.isEncryptionEnabled()) {
                final String encryptionAlias = securityProfileService.getCertificateAliasForPurpose(
                        expectedDynamicPartyName, profile, CertificatePurpose.ENCRYPT);
                assertEquals(discoveredCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptionAlias));
            }
            assertAll(
                    () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, staticPartyName),
                            "Discovery must not write its certificate under the unrelated static party name"),
                    () -> assertFalse(isPartyPresentInTheResponderParties(staticPartyName),
                            "A name-only collision must not associate the unrelated static party with a dynamic responder process"));

            assertStaticParty(staticPartyId, staticPartyName, staticEndpoint,
                    List.of(originalStaticIdentifier));
            assertEquals(staticPartyRows, readPartyRows("test_domain1", staticPartyName));

            final UserMessage subsequentMessage = buildStaticUserMessage(null, "blue_gw", originalStaticIdentifier);
            assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(subsequentMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            assertEquals(staticPartyName, pModeService.findPartyName(originalStaticIdentifier, AP_PARTY_ID_TYPE));
        } finally {
            lookupCounter.remove(lookupValue);
            if (source == DynamicDiscoveryValueSource.FINAL_RECIPIENT) {
                participantConfigurations.remove(lookupValue);
            }
            domainContextProvider.setCurrentDomain(DOMAIN);
            final Party createdParty = multiDomainPModeProvider.getPartyByName(expectedDynamicPartyName);
            if (createdParty != null && createdParty.isDynamic()) {
                multiDomainPModeProvider.removePartiesAndPersist(List.of(expectedDynamicPartyName));
            }
            deleteAllFinalRecipients();
            if (lookupKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupKey);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"party", "alias", "orphan"})
    public void generatedDynamicNameAndAliasOccupancyIsRejectedBeforeMutation(String occupiedResource) throws Exception {
        capturePartyToLookupTestState();
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final String partyIdentifier = "step12-occupied-destination";
        final String generatedName = dynamicPartyNameGenerator.generatePartyName(partyIdentifier, AP_PARTY_ID_TYPE);
        final String occupiedName = "party".equals(occupiedResource) ? generatedName : generatedName + "_rsa_encrypt";
        final X509Certificate certificate = participantConfigurations.get(PARTY_NAME7).getCertificate();
        String lookupKey = null;
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            addParticipantConfiguration(partyIdentifier, partyIdentifier, "bdxr-transport-ebms3-as4-v1p0", PROCESS_IDENTIFIER, certificate);
            if (!"orphan".equals(occupiedResource)) {
                uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                        Map.of("</parties>", "<party name=\"" + occupiedName + "\" endpoint=\"http://static.example.test/msh\">"
                                + "<identifier partyId=\"occupied-static-identity\" partyIdType=\"partyTypeUrn\"/></party></parties>"));
            }
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, certificate, occupiedName, true);
            final List<Map<String, Object>> occupiedRows = readPartyRows("test_domain1", occupiedName);
            final int partyCount = multiDomainPModeProvider.findAllParties().size();
            final UserMessage message = buildStaticUserMessage(null, "blue_gw", partyIdentifier);
            message.setMessageId("occupied-" + occupiedResource + "-step12@domibus.eu");
            lookupKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(message, DynamicDiscoveryValueSource.PARTY_TO);
            final EbMS3Exception error = assertThrows(EbMS3Exception.class,
                    () -> multiDomainPModeProvider.findUserMessageExchangeContext(message, MSHRole.SENDING,
                            ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO));
            LOG.info("Discovery rejected occupied [{}] before party/certificate mutation", occupiedResource, error);
            assertEquals(ErrorCode.EBMS_0003, error.getErrorCodeObject());
            assertEquals(message.getMessageId(), error.getRefToMessageId());
            assertTrue(error.getMessage().contains(occupiedName));
            assertEquals(partyCount, multiDomainPModeProvider.findAllParties().size());
            assertEquals(occupiedRows, readPartyRows("test_domain1", occupiedName));
            assertNull(dynamicPartyDao.findDynamicParty(generatedName));
            assertNull(dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey));
            assertEquals(certificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, occupiedName));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, generatedName + "_rsa_sign"));
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            if (lookupKey != null) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupKey);
            }
            lookupCounter.remove(partyIdentifier);
            participantConfigurations.remove(partyIdentifier);
            deleteAllFinalRecipients();
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void generatedIncomingNamePreservesEnabledCertificateSubjectCheck(boolean profilesActive) throws Exception {
        capturePartyToLookupTestState();
        final boolean originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        final boolean originalSubjectCheck = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK);
        final String senderIdentifier = "sender-subject-step12";
        final String generatedName = dynamicPartyNameGenerator.generatePartyName(senderIdentifier, AP_PARTY_ID_TYPE);
        try {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            uploadPMode(SERVICE_PORT, DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION,
                    Map.of("<initiatorParties>", "<responderParties>", "</initiatorParties>", "</responderParties>",
                            "<initiatorParty name=\"blue_gw\"/>", "<responderParty name=\"blue_gw\"/>"));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, profilesActive);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK, true);
            final Map<String, Integer> countersBefore = new HashMap<>(lookupCounter);
            final UserMessage message = buildStaticUserMessage(null, senderIdentifier, "blue_gw");
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(generatedName, exchange.getSenderParty());
            assertEquals(senderIdentifier, message.getPartyInfo().getFrom().getFromPartyId().getValue());
            final UserMessagePmodeData pmodeData = new UserMessagePmodeData(exchange.getService(), exchange.getAction(), generatedName);
            final X509Certificate matchingCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(12001), "CN=" + senderIdentifier + ",O=eDelivery,C=EU");
            final X509Certificate unrelatedCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(12002), "CN=unrelated-sender,O=eDelivery,C=EU");
            assertDoesNotThrow(() -> authorizationService.authorize(null, matchingCertificate,
                    (eu.domibus.ext.domain.UserMessageDTO) null, MessageTestUtility.SECURITY_PROFILE_DTO_RSA, pmodeData));
            final AuthorizationException error = assertThrows(AuthorizationException.class,
                    () -> authorizationService.authorize(null, unrelatedCertificate,
                            (eu.domibus.ext.domain.UserMessageDTO) null, MessageTestUtility.SECURITY_PROFILE_DTO_RSA, pmodeData));
            LOG.info("Unrelated certificate still rejected with subject check enabled for generated dynamic sender [{}]", generatedName, error);
            assertTrue(error.getMessage().contains("Sender alias verification failed"));
            assertEquals(countersBefore, lookupCounter, "Incoming registration and authorization must not query SMP");
        } finally {
            multiDomainPModeProvider.removePartiesAndPersist(List.of(generatedName));
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive);
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK, originalSubjectCheck);
        }
    }

    @Test
    public void dynamicDiscoveryInSMPTriggeredOnce_clearTruststore_secondTimeDynamicDiscoveryIsTriggeredAgain() throws Exception {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final String finalRecipient1 = FINAL_RECIPIENT1;
        final String finalRecipient1PartyName = DynamicDiscoveryServicePEPPOLConfigurationMockup.participantConfigurations.get(finalRecipient1).getPartyName();
        final UserMessage userMessage = buildUserMessage(finalRecipient1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        List<PartyResponseRo> partyResponseRoList = getPartyList();
        Assertions.assertEquals(2, partyResponseRoList.size());

        PartyResponseRo party1 = partyResponseRoList.stream().filter(party -> party.getName().equals(expectedDynamicPartyName(PARTY_NAME1))).findFirst().orElse(null);
        Assertions.assertNotNull(party1);
        Assertions.assertNotNull(party1.getModificationTime());

        final DynamicDiscoveryLookupEntity dynamicDiscoveryLookupEntity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1);
        assertNotNull(dynamicDiscoveryLookupEntity);
        final Date firstDynamicDiscoveryTime = dynamicDiscoveryLookupEntity.getDynamicDiscoveryTime();

        //clean the truststore so that the receiver party public certificate is removed from the truststore
        cleanTruststore();

        try {
            //sleep 100 milliseconds so that the second DDC lookup time is after the first lookup
            Thread.sleep(100);
        } catch (InterruptedException e) {
            throw new RuntimeException("Error sleeping thread", e);
        }

        //it should trigger a dynamic discovery because the receiver party public certificate is missing from the truststore; to verify if dynamic discovery lookup in SMP is triggered again, we check the dynamic discovery time of the final recipient entity; if the dynamic discovery time is changed,
        //it means that the SMP lookup was performed again; as a reminder, each time an SMP lookup is done for a final recipient, we update the dynamic discovery time of the final recipient entity)
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //verify that the dynamic discovery was triggered again
        final Date dynamicDiscoveryTimeLatest = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1).getDynamicDiscoveryTime();
        assertNotEquals(firstDynamicDiscoveryTime, dynamicDiscoveryTimeLatest);
    }

    private List<PartyResponseRo> getPartyList() throws Exception {
        MvcResult result = resourceTestingHelper.getMockMvc().perform(get("/rest/internal/admin/party/list")
                        .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                        .param("orderBy", "name")
                        .param("asc", "true")
                        .param("page", "0")
                        .param("pageSize", "10")

                )
                .andExpect(status().is2xxSuccessful())
                .andReturn();

        String content = result.getResponse().getContentAsString();
        List<PartyResponseRo> partyResponseRoList = objectMapper.readValue(content, new TypeReference<List<PartyResponseRo>>() {
        });
        return partyResponseRoList;
    }

    @Test
    public void c1SubmitsMessageOnServer1_messageSendingFromC2ToC3IsDoneOnServer2() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //we simulate the following scenario
        //- message is submitted on server 1 and the dynamic discovery is triggered at submission time: Pmode and truststore are updated normally
        //- message is sent from server 2 via JMS listener; in this case the receiver party is not in the Pmode memory
        //we clean the Pmode memory
        refreshPmode();

        //it should trigger a lookup in SMP and the PMode context should be retrieved successfully
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));
    }

    @Test
    public void c1SubmitsMessageWithPartyConfiguredInPmodeAndSignOnlyPolicy() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_ONLY);

        try {
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_ENCRYPTION_ENABLED, false);

            //clean up
            cleanBeforeLookup();

            final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
            //we change the action to match the process tc2Process
            userMessage.getAction().setValue("TC1Leg2");

            //we set the party identifier for the party already configured in the Pmode
            final To toParty = userMessage.getPartyInfo().getTo();
            final PartyId fromPartyId = new PartyId();
            fromPartyId.setValue(PARTY_NAME5);
            fromPartyId.setType("urn:fdc:peppol.eu:2017:identifiers:ap");
            final PartyRole partyRole = new PartyRole();
            partyRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
            toParty.setToRole(partyRole);
            toParty.setToPartyId(fromPartyId);

            //no dynamic discovery should be triggered and no check of the public certificate is done; exception is not raised
            final MessageExchangeConfiguration exchangeConfig = multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertNotNull(exchangeConfig);

        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_ENCRYPTION_ENABLED, true);
        }
    }

    @Test
    public void c1SubmitsMessageToPartyWithExpiredCertificate() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT4);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //it throws an exception because the discovered certificate is expired
        Assertions.assertThrows(AuthenticationException.class, () -> {
            multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
        });

    }

    @Test
    public void deleteDDCCertificatesNotDiscoveredInTheLastPeriod() throws EbMS3Exception, KeyStoreException, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        //uncomment to access the H2 console in the browser; JDBC URL is jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=false
        //Server.createWebServer("-web", "-webAllowOthers", "-webPort", "8082").start();

        //clean up
        cleanBeforeLookup();

        //we check the number of parties in the Pmode before running the test
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(1);

        //we check the number of parties in the truststore before running the test
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(2);

        final String finalRecipient1 = FINAL_RECIPIENT1;//party1
        final String finalRecipient2 = FINAL_RECIPIENT2;//party1
        final String finalRecipient3 = FINAL_RECIPIENT3;//party2
        //we skip finalRecipient4 because it's configured with party3 which has an expired certificate
        final String finalRecipient5 = FINAL_RECIPIENT5;//party4
        String partyName1 = expectedDynamicPartyName(PARTY_NAME1);
        String partyName2 = expectedDynamicPartyName(PARTY_NAME2);
        String partyName4 = expectedDynamicPartyName(PARTY_NAME4);

        //---finalRecipient1, party1, certificate1

        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient1, PARTY_NAME1, 3, 2, 1, 1);

        //we set the DDC time for the finalRecipient1 to 25h ago
        Date ddcTimeFinalRecipient1 = DateUtils.addHours(new Date(), 25 * -1);
        setDynamicDiscoveryTime(finalRecipient1, ddcTimeFinalRecipient1);

        //---finalRecipient2, party1, certificate1
        //we expect the party and the certificate are not added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient2, PARTY_NAME1, 3, 2, 1, 2);
        //we set the DDC time for the finalRecipient2 to 2h ago
        Date ddcTimeFinalRecipient2 = DateUtils.addHours(new Date(), 2 * -1);
        setDynamicDiscoveryTime(finalRecipient2, ddcTimeFinalRecipient2);

        //finalRecipient3, party2, certificate2
        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient3, PARTY_NAME2, 4, 3, 2, 3);
        //we set the DDC time for the finalRecipient3 to 4h ago
        Date ddcTimeFinalRecipient3 = DateUtils.addHours(new Date(), 4 * -1);
        setDynamicDiscoveryTime(finalRecipient3, ddcTimeFinalRecipient3);

        //finalRecipient5, party4, certificate4
        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient5, PARTY_NAME4, 5, 4, 3, 4);
        //we keep the final recipient5 discovery time to the current time

        //we expect 5 entries in the truststore and 4 entries the Pmode
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(4);
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(5);

        //we set the retention to 3h and start clean up
        dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(3, () -> false);

        //start assertions

        //we expect 4 entries in the truststore and 3 entries the Pmode: party 2 was deleted from the Pmode and certificate 2 deleted from the truststore
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(3);
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(4);

        //we expect that the entry for finalRecipient1 was deleted from the database; DDC time is old
        DynamicDiscoveryLookupEntity lookupEntryFinalRecipient1AfterJobRan = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient1);
        Assertions.assertNull(lookupEntryFinalRecipient1AfterJobRan);
        //we expect that the certificate1 is still present in the truststore; it's still used by finalRecipient2
        assertNotNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName1));
        //we expect that the party1 is still present in the PMode responder parties; it's still used by finalRecipient2
        assertTrue(isPartyPresentInTheResponderParties(partyName1));
        //we expect that the party1 is still present in the PMode parties list
        assertNotNull(pModeProvider.getPartyByName(partyName1));

        DynamicDiscoveryLookupEntity lookupEntryFinalRecipient2AfterJobRan = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient2);
        assertNotNull(lookupEntryFinalRecipient2AfterJobRan);


        //we expect that the entry for finalRecipient3 was deleted from the database; DDC time is old
        DynamicDiscoveryLookupEntity lookupEntryFinalRecipient3AfterJobRan = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient3);
        Assertions.assertNull(lookupEntryFinalRecipient3AfterJobRan);
        //we expect that the certificate2 was deleted from the truststore
        Assertions.assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName2));
        //we expect that the party2 was deleted from the PMode responder parties
        Assertions.assertFalse(isPartyPresentInTheResponderParties(partyName2));
        //we expect that the party2 was deleted from the PMode parties list
        Assertions.assertNull(pModeProvider.getPartyByName(partyName2));

        //we expect that the entry for finalRecipient5 is still present int the database; DDC time is new
        DynamicDiscoveryLookupEntity lookupEntryFinalRecipient5AfterJobRan = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient5);
        assertNotNull(lookupEntryFinalRecipient5AfterJobRan);
        //we expect that the certificate4 is still present in the truststore
        assertNotNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName4));
        //we expect that the partyName4 is still present in the PMode responder parties
        assertTrue(isPartyPresentInTheResponderParties(partyName4));
    }

    @Test
    public void testSignalForPartyAndFinalRecipientDeletion() throws EbMS3Exception, XmlProcessingException, IOException {
        Object saveField = ReflectionTestUtils.getField(signalService, "jmsManager");

        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final String finalRecipient1 = FINAL_RECIPIENT1;//party1
        String partyName1 = expectedDynamicPartyName(PARTY_NAME1);

        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(1);

        //---finalRecipient1, party1, certificate1
        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient1, PARTY_NAME1, 3, 2, 1, 1);
        //we set the DDC time for the finalRecipient1 to 25h ago
        Date ddcTimeFinalRecipient1 = DateUtils.addHours(new Date(), 25 * -1);
        setDynamicDiscoveryTime(finalRecipient1, ddcTimeFinalRecipient1);

        setClusteredProperty(true);
        try {
            //we verify that the URL for final recipient is present in the cache
            assertTrue(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(finalRecipient1));
            //we simulate the signal to the other servers

            ReflectionTestUtils.setField(signalService, "jmsManager", new JMSManagerImpl() {
                @Override
                public void sendMessageToTopic(JmsMessage message, Topic destination, boolean excludeOrigin) {
                    LOG.info("Jms override [{}] [{}]", message, destination);

                    final String commandName = message.getProperties().get(Command.COMMAND);
                    if (dynamicDiscoveryDeletePmodePartiesCommandTask.canHandle(commandName)) {
                        dynamicDiscoveryDeletePmodePartiesCommandTask.execute(message.getProperties());
                    }
                    if (dynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask.canHandle(commandName)) {
                        dynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask.execute(message.getProperties());
                    }
                }
            });
            signalService.signalDeleteFinalRecipientCache(Arrays.asList(finalRecipient1));
            //we verify that the URL for final recipient was removed from the cache
            assertFalse(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(finalRecipient1));

            //we verify that the party is present in the PMode party list
            assertNotNull(pModeProvider.getPartyByName(partyName1));
            signalService.signalDeletePmodeParties(Arrays.asList(partyName1));
            assertNull(pModeProvider.getPartyByName(partyName1));

            //check that there are no processes which contain the party name in the responder parties
            assertFalse(isPartyPresentInTheResponderParties(partyName1));
        } finally {
            setClusteredProperty(false);
            ReflectionTestUtils.setField(signalService, "jmsManager", saveField);
        }
    }

    protected boolean isPartyPresentInTheResponderParties(String partyName) {

        final Collection<Process> dynamicSenderProcesses = ((DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider()).getDynamicProcesses(MSHRole.SENDING);
        return dynamicSenderProcesses.stream().filter(process -> {
            final Set<Party> responderParties = process.getResponderParties();
            return responderParties.stream().filter(party -> party.getName().equals(partyName)).count() > 0;
        }).count() > 0;
    }

    protected void setDynamicDiscoveryTime(String finalRecipient, Date date) {
        final DynamicDiscoveryLookupEntity finalRecipient1Entity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
        finalRecipient1Entity.setDynamicDiscoveryTime(date);
        dynamicDiscoveryLookupDao.createOrUpdate(finalRecipient1Entity);
    }


    private void cleanBeforeLookup() throws IOException {
        cleanTruststore();
        deleteAllFinalRecipients();
        refreshPmode();
    }

    private void refreshPmode() {
        multiDomainPModeProvider.refresh();
    }

    private void cleanTruststore() throws IOException {
        certificateTestUtils.resetTruststore("keystores/gateway_truststore_dyn_disc.p12", "test123");
    }

    private String expectedDynamicPartyName(String partyIdentifier) {
        return dynamicPartyNameGenerator.generatePartyName(partyIdentifier, AP_PARTY_ID_TYPE);
    }

    private void doLookupForFinalRecipient(String finalRecipient) throws EbMS3Exception {
        domainContextProvider.setCurrentDomain(DOMAIN);
        final UserMessage userMessage = buildUserMessage(finalRecipient);
        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();

        //do the lookup based on final recipient
        dynamicDiscoveryPModeProvider.lookupAndUpdateConfigurationForToPartyId(getFinalRecipientCacheKey(finalRecipient), userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
    }

    private void doLookupForFinalRecipient(String finalRecipient,
                                           String partyIdentifier,
                                           int expectedTruststoreEntriesAfterLookup,
                                           int expectedPmodePartiesAfterLookup,
                                           int expectedResponderPartiesAfterLookup,
                                           int expectedDDCLookupEntriesInDatabase) throws EbMS3Exception {
        doLookupForFinalRecipient(finalRecipient, partyIdentifier, expectedDynamicPartyName(partyIdentifier),
                expectedTruststoreEntriesAfterLookup, expectedPmodePartiesAfterLookup,
                expectedResponderPartiesAfterLookup, expectedDDCLookupEntriesInDatabase);
    }

    private void doLookupForFinalRecipient(String finalRecipient,
                                           String partyIdentifier,
                                           String partyName,
                                           int expectedTruststoreEntriesAfterLookup,
                                           int expectedPmodePartiesAfterLookup,
                                           int expectedResponderPartiesAfterLookup,
                                           int expectedDDCLookupEntriesInDatabase) throws EbMS3Exception {
        final UserMessage userMessage = buildUserMessage(finalRecipient);
        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();

        //do the lookup based on final recipient
        dynamicDiscoveryPModeProvider.lookupAndUpdateConfigurationForToPartyId(getFinalRecipientCacheKey(finalRecipient), userMessage, DynamicDiscoveryValueSource.FINAL_RECIPIENT);

        //verify that the party to was added in the UserMessage
        final String toParty = userMessage.getPartyInfo().getToParty();
        assertEquals(partyIdentifier, toParty);
        assertEquals(AP_PARTY_ID_TYPE, userMessage.getPartyInfo().getTo().getToPartyId().getType());
        //verify that the party certificate was added in the truststore
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(expectedTruststoreEntriesAfterLookup);

        //verify that the party was added in the list of available parties in the Pmode
        dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheListOfPartiesFromPmode(expectedPmodePartiesAfterLookup, partyName);

        //verify that the party was added in the responder parties for all process
        dynamicDiscoveryAssertionUtil.verifyIfPartyIsPresentInTheResponderPartiesForAllProcesses(expectedResponderPartiesAfterLookup, partyName);

        //verify that the final recipient was added in the database
        dynamicDiscoveryAssertionUtil.verifyThatDynamicDiscoveryLookupWasAddedInTheDatabase(expectedDDCLookupEntriesInDatabase, finalRecipient, partyIdentifier);
        assertEquals(partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient).getPartyName());
    }


    private void deleteAllFinalRecipients() {
        //we delete the final recipient entries from the database and we clear the memory cache
        final List<DynamicDiscoveryLookupEntity> allLookupEntities = dynamicDiscoveryLookupDao.findAll();
        dynamicDiscoveryLookupDao.deleteAll(allLookupEntities);
        dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
    }

    private List<StoreEntry> keepOnlyInitialCertificates(List<String> initialAliasesInTheTruststore) {
        List<StoreEntry> trustStoreEntries = multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN);
        //we delete any other certificates apart from blue and red to have a clean state
        final Collection<StoreEntry> certificatesToBeDeleted = trustStoreEntries.stream().filter(trustStoreEntry -> !initialAliasesInTheTruststore.contains(trustStoreEntry.getName())).collect(Collectors.toList());
        certificatesToBeDeleted.stream().forEach(trustStoreEntry -> multiDomainCertificateProvider.removeCertificateFromTrustStore(DOMAIN, trustStoreEntry.getName()));

        //check that we have only the initial certificates
        trustStoreEntries = multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN);
        assertEquals(2, trustStoreEntries.size());

        return trustStoreEntries;
    }

    protected String getFinalRecipientCacheKey(String finalRecipient) {
        return finalRecipient + "cacheKey";
    }

    private UserMessage buildUserMessage(String finalRecipient) {
        UserMessage userMessage = new UserMessage();
        final MpcEntity mpc = new MpcEntity();
        mpc.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC");
        userMessage.setMpc(mpc);

        Set<MessageProperty> messageProperties = new HashSet<>();
        final MessageProperty finalRecipientProperty = new MessageProperty();
        finalRecipientProperty.setName("finalRecipient");
        finalRecipientProperty.setValue(finalRecipient);
        messageProperties.add(finalRecipientProperty);
        userMessage.setMessageProperties(messageProperties);

        ServiceEntity serviceEntity = new ServiceEntity();
        serviceEntity.setValue("bdx:noprocess");
        serviceEntity.setType("tc1");
        userMessage.setService(serviceEntity);

        final ActionEntity actionEntity = new ActionEntity();
        actionEntity.setValue("TC1Leg1");
        userMessage.setAction(actionEntity);

        final PartyInfo partyInfo = new PartyInfo();
        From from = new From();
        final PartyId fromPartyId = new PartyId();
        fromPartyId.setValue("blue_gw");
        fromPartyId.setType("urn:fdc:peppol.eu:2017:identifiers:ap");
        final PartyRole partyRole = new PartyRole();
        partyRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
        from.setFromRole(partyRole);
        from.setFromPartyId(fromPartyId);
        partyInfo.setFrom(from);

        partyInfo.setTo(new To());

        userMessage.setPartyInfo(partyInfo);
        return userMessage;
    }

    @Test
    public void testGetAllowedSMPCertificatePolicyOIDsPropertyNotDefined() throws XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        final String initialValue = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION);

        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                "");

        assertTrue(CollectionUtils.isEmpty(dynamicDiscoveryService.getAllowedSMPCertificatePolicyOIDs()));

        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                initialValue);
    }

    @Test
    public void testGetAllowedSMPCertificatePolicyOIDsPropertyWithOne() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        final String initialValue = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION);

        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                CERTIFICATE_POLICY_QCP_NATURAL);

        final List<String> allowedSMPCertificatePolicyOIDs = dynamicDiscoveryService.getAllowedSMPCertificatePolicyOIDs();
        assertEquals(1, allowedSMPCertificatePolicyOIDs.size());
        assertTrue(allowedSMPCertificatePolicyOIDs.contains(CERTIFICATE_POLICY_QCP_NATURAL));

        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                initialValue);
    }


    @Test
    public void testGetAllowedSMPCertificatePolicyOIDsPropertyWithMultipleAndSpaces() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        final String initialValue = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION);

        String newValue = CERTIFICATE_POLICY_QCP_NATURAL
                + "," + CERTIFICATE_POLICY_QCP_LEGAL
                + ", " + CERTIFICATE_POLICY_QCP_NATURAL_QSCD
                + " ,     " + CERTIFICATE_POLICY_QCP_LEGAL_QSCD;
        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                newValue);

        final List<String> allowedSMPCertificatePolicyOIDs = dynamicDiscoveryService.getAllowedSMPCertificatePolicyOIDs();
        assertEquals(4, allowedSMPCertificatePolicyOIDs.size());
        assertEquals(CERTIFICATE_POLICY_QCP_NATURAL, allowedSMPCertificatePolicyOIDs.get(0));
        assertEquals(CERTIFICATE_POLICY_QCP_LEGAL, allowedSMPCertificatePolicyOIDs.get(1));
        assertEquals(CERTIFICATE_POLICY_QCP_NATURAL_QSCD, allowedSMPCertificatePolicyOIDs.get(2));
        assertEquals(CERTIFICATE_POLICY_QCP_LEGAL_QSCD, allowedSMPCertificatePolicyOIDs.get(3));

        domibusPropertyProvider.setProperty(currentDomain,
                DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION,
                initialValue);
    }

    @Test
    public void testIsValidEndpointForNullPeriod() {
        boolean result = dynamicDiscoveryService.isValidEndpoint(null, null);

        assertTrue(result, "If period is not given the endpoint must be considered as valid!");
    }

    @Test
    public void testIsValidEndpointForValidPeriod() {
        Date currentDate = Calendar.getInstance().getTime();

        final DateUtilImpl dateUtil = new DateUtilImpl();

        final OffsetDateTime startDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, -1));
        final OffsetDateTime endDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, +1));
        boolean result = dynamicDiscoveryService.isValidEndpoint(startDate, endDate);

        assertTrue(result);
    }

    @Test
    public void testIsValidEndpointForNotYetValid() {
        final DateUtilImpl dateUtil = new DateUtilImpl();
        Date currentDate = Calendar.getInstance().getTime();
        OffsetDateTime fromDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, 1));
        OffsetDateTime toDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, 2));

        boolean result = dynamicDiscoveryService.isValidEndpoint(fromDate, toDate);
        assertFalse(result);
    }

    @Test
    public void testIsValidEndpointForExpired() {
        final DateUtilImpl dateUtil = new DateUtilImpl();
        Date currentDate = Calendar.getInstance().getTime();
        OffsetDateTime fromDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, -2));
        OffsetDateTime toDate = dateUtil.convertDateToOffsetDateTime(DateUtils.addDays(currentDate, -1));

        boolean result = dynamicDiscoveryService.isValidEndpoint(fromDate, toDate);
        assertFalse(result);
    }

    @Test
    public void testSmlZoneEmpty() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();

        final String initialValue = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SMLZONE);

        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SMLZONE, "");

        Assertions.assertThrows(DomibusCoreException.class, () -> {
            dynamicDiscoveryService.lookupInformation("domain",
                    "participantId_expired",
                    "participantIdScheme",
                    "scheme::value",
                    "urn:epsosPatientService::List",
                    "ehealth-procid-qns");
        });

        domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SMLZONE, initialValue);
    }

    /** SMP 2.7 exposes locator, fetcher and reader configuration through the service inside its client wrapper. */
    private DynamicDiscoveryService createSmpClientService(AbstractDynamicDiscoveryService discoveryService) {
        return (DynamicDiscoveryService) discoveryService.createDynamicDiscoveryClient().getService();
    }

    @Test
    public void createDynamicDiscoveryClientWithOneSmlZone() {
        final DynamicDiscoveryService dynamicDiscoveryClient = createSmpClientService(dynamicDiscoveryServiceRealInstance);
        final IMetadataLocator metadataLocator = dynamicDiscoveryClient.getMetadataLocator();
        assertInstanceOf(DefaultBDXRLocator.class, metadataLocator);
        final DefaultBDXRLocator defaultBDXRLocator = (DefaultBDXRLocator) metadataLocator;
        final List<String> topDnsDomains = defaultBDXRLocator.getTopDnsDomains();
        assertTrue(CollectionUtils.isNotEmpty(topDnsDomains));
        assertEquals(1, topDnsDomains.size());
        assertEquals("acc.edelivery.tech.ec.europa.eu", topDnsDomains.get(0));
    }

    @Test
    public void createDynamicDiscoveryClientWithMultipleSmlZones() {
        final String initialSmlZoneValue = domibusPropertyProvider.getProperty(DOMIBUS_SMLZONE);
        String smlZone1 = "zone1.edelivery.tech.ec.europa.eu";
        String smlZone2 = "zone2.edelivery.tech.ec.europa.eu";
        String smlZonePropertyValueWithMultipleSmlZones = smlZone1 + "," + smlZone2;
        domibusPropertyProvider.setProperty(DOMIBUS_SMLZONE, smlZonePropertyValueWithMultipleSmlZones);

        try {
            final DynamicDiscoveryService dynamicDiscoveryClient = createSmpClientService(dynamicDiscoveryServiceRealInstance);
            final IMetadataLocator metadataLocator = dynamicDiscoveryClient.getMetadataLocator();
            assertInstanceOf(DefaultBDXRLocator.class, metadataLocator);
            final DefaultBDXRLocator defaultBDXRLocator = (DefaultBDXRLocator) metadataLocator;
            final List<String> topDnsDomains = defaultBDXRLocator.getTopDnsDomains();
            assertTrue(CollectionUtils.isNotEmpty(topDnsDomains));
            assertEquals(2, topDnsDomains.size());
            assertTrue(topDnsDomains.contains(smlZone1));
            assertTrue(topDnsDomains.contains(smlZone2));
        } finally {
            domibusPropertyProvider.setProperty(DOMIBUS_SMLZONE, initialSmlZoneValue);
        }
    }

    /** JEE8 supplies a fixed OASIS 1.0/2.0 reader list; configurable lookup services belong to the newer client. */
    @Test
    public void createOasisDynamicDiscoveryClientWithSupportedExtensions() {
        final DynamicDiscoveryService dynamicDiscoveryClient = createSmpClientService(dynamicDiscoveryServiceRealInstance);
        final List<IExtension> extensions = ((DefaultBDXRReader) dynamicDiscoveryClient.getMetadataReader()).getExtensions();
        assertEquals(2, extensions.size());
        assertInstanceOf(OasisSMP10Extension.class, extensions.get(0));
        assertInstanceOf(OasisSMP20Extension.class, extensions.get(1));
    }

    /** The JEE8 Peppol client configures its single supported document reader. */
    @Test
    public void createPeppolDynamicDiscoveryClientWithSupportedExtension() {
        final DynamicDiscoveryService dynamicDiscoveryClient = createSmpClientService(dynamicDiscoveryServicePEPPOL);
        final List<IExtension> extensions = ((DefaultBDXRReader) dynamicDiscoveryClient.getMetadataReader()).getExtensions();
        assertEquals(1, extensions.size());
        assertInstanceOf(PeppolSMPExtension.class, extensions.get(0));
    }

    // Retained JEE10 scenarios: SMP 2.7 on JEE8 has no client-instance cache, configurable lookup services,
    // or the JEE10 SMP JWT/mTLS configuration path. Their original assertions stay below for future propagation;
    // the supported JEE8 extension checks remain executable above.
    // @Test
    // public void createDynamicDiscoveryClientForMultipleDomainsWithCaching() {
    //     domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    //     try {
    //         final DynamicDiscoveryService firstDynamicDiscoveryClient = dynamicDiscoveryServiceRealInstance.getDynamicDiscoveryClient();
    //         Assertions.assertNotNull(firstDynamicDiscoveryClient);
    //         final DynamicDiscoveryService secondDynamicDiscoveryClient = dynamicDiscoveryServiceRealInstance.getDynamicDiscoveryClient();
    //         //check that the client is cached
    //         Assertions.assertEquals(firstDynamicDiscoveryClient, secondDynamicDiscoveryClient);
    //
    //         Domain red = new Domain("red", "red");
    //         domainContextProvider.setCurrentDomain(red);
    //
    //         final DynamicDiscoveryService firstDynamicDiscoveryClientRed = dynamicDiscoveryServiceRealInstance.getDynamicDiscoveryClient();
    //         Assertions.assertNotNull(firstDynamicDiscoveryClientRed);
    //         final DynamicDiscoveryService secondDynamicDiscoveryClientRed = dynamicDiscoveryServiceRealInstance.getDynamicDiscoveryClient();
    //         //check that the client for the default domain is different from the red domain
    //         Assertions.assertNotEquals(firstDynamicDiscoveryClient, secondDynamicDiscoveryClientRed);
    //     } finally {
    //         domainContextProvider.setCurrentDomain(DomainService.DEFAULT_DOMAIN);
    //     }
    // }

    // @ParameterizedTest
    // @CsvSource({
    //         DOMIBUS_DYNAMICDISCOVERY_PEPPOLCLIENT_REGEX_CERTIFICATE_SUBJECT_VALIDATION + ",.*",
    //         DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_REGEX_CERTIFICATE_SUBJECT_VALIDATION + ",.*",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_CERTIFICATE_POLICY_OID_VALIDATION + ",2.5.29.32.0,0.4.0.194112.1.1",
    //         DOMIBUS_DYNAMICDISCOVERY_SMP_URL + ",http://localhost:9090",
    //         DOMIBUS_SMLZONE + ",mySmlZone",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_DNS_LOOKUP_TYPES + ",NAPTR",
    //         DOMIBUS_DYNAMICDISCOVERY_REDIRECTION_ENABLED + ",false",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_ALIAS + ",blue_tls",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_PASSWORD + ",test123",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_CLIENT_ID + ",myClientId",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SCOPE + ",myScope",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SERVER_URL + ",http://authorizationServer:9090",
    //         DOMIBUS_DYNAMICDISCOVERY_CLIENT_WILDCARD_DOCUMENT_SCHEMES + ",myWildcardScheme",
    // })
    // void dynamicDiscoveryClientCacheForDomainIsClearedOnPropertyUpdate(String propertyName, String propertyValue) throws Exception {
    //     //we initialize the Pmode provider for the current domain
    //     uploadPMode();
    //     final PModeProvider currentPModeProvider = multiDomainPModeProvider.getCurrentPModeProvider();
    //     Assertions.assertInstanceOf(DynamicDiscoveryPModeProvider.class, currentPModeProvider);
    //     DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) currentPModeProvider;
    //
    //     final String initialValue = domibusPropertyProvider.getProperty(propertyName);
    //     try {
    //         final eu.domibus.core.pmode.provider.dynamicdiscovery.AbstractDynamicDiscoveryService dynamicDiscoveryService = (eu.domibus.core.pmode.provider.dynamicdiscovery.AbstractDynamicDiscoveryService) dynamicDiscoveryPModeProvider.getDynamicDiscoveryService();
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService firstInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //
    //         //check that the client is cached
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService secondInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //         Assertions.assertEquals(firstInstanceDynamicDiscoveryService, secondInstanceDynamicDiscoveryService);
    //
    //         //updating the dynamic discovery property should clear the cache
    //         domibusPropertyProvider.setProperty(propertyName, propertyValue);
    //
    //         //check that after the property update a new instance of the dynamic discovery client is created
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService thirdInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //         Assertions.assertNotEquals(firstInstanceDynamicDiscoveryService, thirdInstanceDynamicDiscoveryService);
    //     } finally {
    //         domibusPropertyProvider.setProperty(propertyName, StringUtils.defaultString(initialValue));
    //     }
    // }

    // @Test
    // public void dynamicDiscoveryClientCacheWhenTruststoreIsChanged() throws IOException {
    //     //we initialize the Pmode provider for the current domain
    //     uploadPMode();
    //     final PModeProvider currentPModeProvider = multiDomainPModeProvider.getCurrentPModeProvider();
    //     Assertions.assertInstanceOf(DynamicDiscoveryPModeProvider.class, currentPModeProvider);
    //     DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) currentPModeProvider;
    //
    //     try {
    //         final eu.domibus.core.pmode.provider.dynamicdiscovery.AbstractDynamicDiscoveryService dynamicDiscoveryService = (eu.domibus.core.pmode.provider.dynamicdiscovery.AbstractDynamicDiscoveryService) dynamicDiscoveryPModeProvider.getDynamicDiscoveryService();
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService firstInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //
    //         //check that the client is cached
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService secondInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //         Assertions.assertEquals(firstInstanceDynamicDiscoveryService, secondInstanceDynamicDiscoveryService);
    //
    //         //signaling that the truststore was updated should clear the cache
    //         signalService.signalTrustStoreUpdate(domainContextProvider.getCurrentDomain());
    //
    //         //check that after the property update a new instance of the dynamic discovery client is created
    //         eu.europa.ec.dynamicdiscovery.service.impl.DynamicDiscoveryService thirdInstanceDynamicDiscoveryService = dynamicDiscoveryService.getDynamicDiscoveryClient();
    //         Assertions.assertNotEquals(firstInstanceDynamicDiscoveryService, thirdInstanceDynamicDiscoveryService);
    //     } finally {
    //     }
    // }

    // @Test
    // public void createOasisDynamicDiscoveryClientWithMultipleExtensions() {
    //     final String oasisDocumentExtensions = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_DOCUMENT_EXTENSIONS);
    //     String smlZonePropertyValueWithMultipleSmlZones = "oasisSMP20Extension=oasis-bdxr-smp-2,meta:service1;oasisSMP10Extension=meta:smp";
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_DOCUMENT_EXTENSIONS, smlZonePropertyValueWithMultipleSmlZones);
    //
    //     try {
    //         final DynamicDiscoveryService dynamicDiscoveryClient = dynamicDiscoveryServiceRealInstance.createDynamicDiscoveryClient();
    //         final List<IExtension> extensions = dynamicDiscoveryClient.getExtensions();
    //         Assertions.assertNotNull(extensions);
    //         Assertions.assertEquals(2, extensions.size());
    //         assertInstanceOf(OasisSMP20Extension.class, extensions.get(0));
    //         final OasisSMP20Extension oasisSMP20Extension = (OasisSMP20Extension) extensions.get(0);
    //         final List<String> oasisSmp20LookupServices = oasisSMP20Extension.lookupServices();
    //         Assertions.assertEquals(2, oasisSmp20LookupServices.size());
    //         Assertions.assertEquals("oasis-bdxr-smp-2", oasisSmp20LookupServices.get(0));
    //         Assertions.assertEquals("meta:service1", oasisSmp20LookupServices.get(1));
    //
    //         assertInstanceOf(OasisSMP10Extension.class, extensions.get(1));
    //         final OasisSMP10Extension oasisSMP10Extension = (OasisSMP10Extension) extensions.get(1);
    //         final List<String> oasisSmp10LookupServices = oasisSMP10Extension.lookupServices();
    //         Assertions.assertEquals(1, oasisSmp10LookupServices.size());
    //         Assertions.assertEquals("meta:smp", oasisSmp10LookupServices.get(0));
    //     } finally {
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_OASISCLIENT_DOCUMENT_EXTENSIONS, oasisDocumentExtensions);
    //     }
    // }

    // @Test
    // public void createOasisDynamicDiscoveryClientWithJWTAuthorizationAndMtls() {
    //     final Boolean smpMtlsActive = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_ACTIVE);
    //     final String mTlsPrivateCertificateAlias = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_ALIAS);
    //     final String mTlsPrivateCertificatePassword = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_PASSWORD);
    //     final Boolean jwtAuthorization = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_ACTIVE);
    //     String clientId = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_CLIENT_ID);
    //     String scope = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SCOPE);
    //     String authorizationUrl = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SERVER_URL);
    //     final Boolean jwtAuthorizationMtlsActive = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_MTLS_ACTIVE);
    //
    //     domibusPropertyProvider.setBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_ACTIVE, true);
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_ALIAS, "blue_tls");
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_PASSWORD, "test1234");
    //     domibusPropertyProvider.setBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_ACTIVE, true);
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_CLIENT_ID, "myClientId");
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SCOPE, "myScope");
    //     domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SERVER_URL, "http://localhost:8080/auth");
    //     domibusPropertyProvider.setBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_MTLS_ACTIVE, true);
    //
    //     try {
    //         final DynamicDiscoveryService dynamicDiscoveryClient = dynamicDiscoveryServiceRealInstance.createDynamicDiscoveryClient();
    //         final IDocumentFetcher documentFetcher = dynamicDiscoveryClient.getDocumentFetcher();
    //         Assertions.assertNotNull(documentFetcher);
    //         assertInstanceOf(DefaultURLFetcher.class, documentFetcher);
    //         final DefaultURLFetcher defaultUrlFetcher = (DefaultURLFetcher) documentFetcher;
    //         //if we got here it means that the URL fetcher was created with mtls and jwt authorization
    //     } finally {
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_ACTIVE, BooleanUtils.toStringTrueFalse(smpMtlsActive));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_ALIAS, StringUtils.defaultString(mTlsPrivateCertificateAlias));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SMP_MTLS_PRIVATE_CERTIFICATE_PASSWORD, StringUtils.defaultString(mTlsPrivateCertificatePassword));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_ACTIVE, BooleanUtils.toStringTrueFalse(jwtAuthorization));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_CLIENT_ID, StringUtils.defaultString(clientId));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SCOPE, StringUtils.defaultString(scope));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_SERVER_URL, StringUtils.defaultString(authorizationUrl));
    //         domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_JWT_AUTHORIZATION_MTLS_ACTIVE, BooleanUtils.toStringTrueFalse(jwtAuthorizationMtlsActive));
    //     }
    // }

    // @Test
    // public void createPeppolDynamicDiscoveryClientWithMultipleExtensions() throws IOException {
    //     final DynamicDiscoveryService dynamicDiscoveryClient = dynamicDiscoveryServicePEPPOL.createDynamicDiscoveryClient();
    //     final List<IExtension> extensions = dynamicDiscoveryClient.getExtensions();
    //     Assertions.assertNotNull(extensions);
    //     Assertions.assertEquals(1, extensions.size());
    //     assertInstanceOf(PeppolSMPExtension.class, extensions.get(0));
    //     final PeppolSMPExtension oasisSMP10Extension = (PeppolSMPExtension) extensions.get(0);
    //     final List<String> peppolLookupServices = oasisSMP10Extension.lookupServices();
    //     Assertions.assertEquals(1, peppolLookupServices.size());
    //     Assertions.assertEquals("meta:smp", peppolLookupServices.get(0));
    // }

    @Test
    public void createDynamicDiscoveryClientWithStaticSmpUrl() throws TechnicalException {
        String staticSmpUrl = "http://localhost:8080/staticSmp";
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_SMP_URL, staticSmpUrl);

        try {
            final DynamicDiscoveryService dynamicDiscoveryClient = createSmpClientService(dynamicDiscoveryServiceRealInstance);
            final IMetadataLocator metadataLocator = dynamicDiscoveryClient.getMetadataLocator();
            assertInstanceOf(StaticMapMetadataLocator.class, metadataLocator);
            final StaticMapMetadataLocator staticMapMetadataLocator = (StaticMapMetadataLocator) metadataLocator;
            final URI lookedUpSmpUrl = staticMapMetadataLocator.lookup("partId", "partScheme");
            assertEquals(staticSmpUrl, lookedUpSmpUrl.toString());
        } finally {
            domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_SMP_URL, "");
        }
    }

//    @Test
//    public void testMethodVerifyIfReceiverPublicCertificateIsInTheTruststoreNotCalledBecauseReceiverPartyIsStatic() throws MessagingProcessingException, EbMS3Exception, IOException {
//        setUpTest();
//
//        domibusPropertyProvider.setProperty(DOMIBUS_RECEIVER_CERTIFICATE_VALIDATION_ONSENDING, "false");
//        domibusPropertyProvider.setProperty(DOMIBUS_SENDER_CERTIFICATE_VALIDATION_ONSENDING, "false");
//        domibusPropertyProvider.setProperty(DOMAIN, DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
//
//        Mockito.when(mshDispatcher.dispatch(Mockito.any(SOAPMessage.class), Mockito.any(String.class), Mockito.any(Policy.class), Mockito.any(LegConfiguration.class), Mockito.any(String.class)))
//                .thenReturn(Mockito.mock(SOAPMessage.class));
//
//        String messageId = itTestsService.sendMessageWithStatus(MessageStatus.WAITING_FOR_RETRY);
//        UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId, MSHRole.SENDING);
//        userMessageLog.setScheduled(false);
//        userMessageLog.setSendAttempts(5);
//        NotificationStatusEntity entity = notificationStatusDao.findOrCreate(NotificationStatus.REQUIRED);
//        userMessageLog.setNotificationStatus(entity);
//        userMessageLogDao.update(userMessageLog);
//
//        LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
//        messageSenderErrorHandler.handleError(new Exception());
//
//        Mockito.verify(mockAppender, Mockito.atLeastOnce()).doAppend(logCaptor.capture());
//        List<ILoggingEvent> loggingEvents = logCaptor.getAllValues();
//        assertTrue(loggingEvents.stream().anyMatch(event -> event.getMessage().contains("is not dynamic, skipping the verification of the public certificate")));
//
//        deleteAllMessages(messageId);
//    }

//    private void setUpTest() throws IOException, XmlProcessingException {
//        uploadPMode();
//
//        Mockito.when(backendConnectorProvider.getBackendConnector(ArgumentMatchers.anyString()))
//                .thenReturn(backendConnectorMock);
//
//        setUpLoggerForTesting();
//    }

//    private void setUpLoggerForTesting() {
//        // setup logging for testing:
//        MockitoAnnotations.openMocks(this);
//        ch.qos.logback.classic.Logger rootLogger = (ch.qos.logback.classic.Logger)
//                org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
//        rootLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
//        rootLogger.addAppender(mockAppender);
//    }

    @Test
    public void testDynamicPartyPersisted() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //we clean the Pmode memory
        //if it hadn't been persisted, the party would have been lost
        refreshPmode();

        //we prove it is not lost
        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        Boolean exists = dynamicDiscoveryPModeProvider.getConfiguration().getBusinessProcesses().getParties().stream()
                .anyMatch(party -> party.getName().equals(expectedDynamicPartyName(PARTY_NAME1)));
        assertTrue(exists);

        //double-check it is in db
        DynamicParty dynamicParty = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNotNull(dynamicParty);
    }

    @Test
    public void testDynamicPartyNotLostWhenUploadingPmode() throws
            EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        //check dynamic party is added in db
        DynamicParty dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNull(dynamicParty1);

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        //check dynamic party is added in db
        dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNotNull(dynamicParty1);

        //we upload pmode again
        final InputStream inputStream = new ClassPathResource("dataset/pmode/PModeTemplate.xml").getInputStream();
        pModeService.updatePModeFile(IOUtils.toByteArray(inputStream), "PModeTemplate.xml");

        //verify that the dynamic party is still in the db
        dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNotNull(dynamicParty1);

        refreshPmode();
        //we prove it is not lost
        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        Boolean exists = dynamicDiscoveryPModeProvider.getConfiguration().getBusinessProcesses().getParties().stream()
                .anyMatch(party -> party.getName().equals(expectedDynamicPartyName(PARTY_NAME1)));
        assertTrue(exists);

    }

    /**
     * Creates a dynamic receiver through FINAL_RECIPIENT discovery and restores its temporary party, lookup and
     * endpoint-cache entries. The existing test teardown restores the captured PMode and truststore after close.
     * Setup runs inside the try-with-resources scope so partial discovery failures also restore changed properties.
     */
    private class ManualPartyRemovalFixture implements AutoCloseable {
        private final String finalRecipient;
        private final String partyName = expectedDynamicPartyName(PARTY_NAME_20);
        private final boolean profilesActive;
        private final boolean originalProfilesActive;
        private String lookupCacheKey;
        private SecurityProfileConfiguration configuration;
        private Map<String, X509Certificate> certificates;
        private String signAlias;
        private String encryptAlias;
        private X509Certificate signCertificate;
        private X509Certificate encryptCertificate;
        private byte[] uploadedPmode;

        private ManualPartyRemovalFixture(String finalRecipient, boolean profilesActive) {
            capturePartyToLookupTestState();
            this.finalRecipient = finalRecipient;
            this.profilesActive = profilesActive;
            originalProfilesActive = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE);
        }

        /** Registers the SMP endpoint fixture and uses the real sending PMode resolution to persist the receiver. */
        private void discoverReceiver() throws Exception {
            configureEndpointCertificates();
            final UserMessage message = buildUserMessage(finalRecipient);
            message.setMessageId(UUID.randomUUID() + "@domibus.eu");
            lookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(message, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertNotNull(exchange);
            assertEquals(partyName, exchange.getReceiverParty());
            assertNotNull(dynamicPartyDao.findDynamicParty(partyName));
            assertEquals(signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, signAlias));
            assertEquals(encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, encryptAlias));
        }

        /** Selects legacy aliases or distinct RSA SIGN/ENCRYPT aliases before the first discovery lookup. */
        private void configureEndpointCertificates() throws Exception {
            initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
            cleanBeforeLookup();
            domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, profilesActive);
            uploadedPmode = pModeService.getPModeFile(pModeService.getCurrentPMode().getId());
            configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa");
            assertEquals(!profilesActive, configuration.isLegacyConfiguration());
            certificates = participantConfigurations.get(FINAL_RECIPIENT20).getEndpoint().getCertificates();
            addParticipantConfiguration(finalRecipient, PARTY_NAME_20, configuration.getTransportProfile(), PROCESS_IDENTIFIER, certificates);
            resetLookupCounter(finalRecipient);
            signAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN);
            encryptAlias = securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.ENCRYPT);
            signCertificate = certificates.get("http://www.w3.org/2002/03/xkms#Signature");
            encryptCertificate = profilesActive ? certificates.get("http://www.w3.org/2002/03/xkms#Encryption") : signCertificate;
            if (profilesActive) {
                assertNotEquals(signAlias, encryptAlias);
                assertNotEquals(signCertificate, encryptCertificate);
            }
        }

        /** Builds the same retained-party list submitted by Admin Console Parties Save. */
        private List<eu.domibus.api.party.Party> retainedParties() {
            final List<eu.domibus.api.party.Party> parties = partyService.getParties(null, null, null, null, null, 0, 1000);
            assertTrue(parties.removeIf(party -> partyName.equals(party.getName())));
            return parties;
        }

        /** Reads cache contents directly so URL lookup cannot hide missing publication by loading from the DB. */
        private void assertDiscoveryMetadataPresent(int expectedSmpLookups) {
            final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup, "The discovered receiver must have a persisted lookup");
            final EndpointInfo endpoint = assertInstanceOf(EndpointInfo.class,
                    domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey));
            assertAll("Persisted and cached discovery metadata must agree with the receiver",
                    () -> assertEquals(partyName, lookup.getPartyName()),
                    () -> assertEquals(DynamicDiscoveryValueSource.FINAL_RECIPIENT, lookup.getDynamicDiscoveryValueSource()),
                    () -> assertEquals(finalRecipient, lookup.getFinalRecipientValue()),
                    () -> assertEquals(endpoint.getAddress(), lookup.getFinalRecipientUrl()),
                    () -> assertEquals(lookup.getFinalRecipientUrl(), dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().get(finalRecipient)),
                    () -> assertEquals(certificates, endpoint.getCertificates(), "Cached SIGN/ENCRYPT metadata must match the SMP fixture"),
                    () -> assertEquals(expectedSmpLookups, getLookupCounter(finalRecipient), "Unexpected number of SMP lookups"));
        }

        private void assertDiscoveryMetadataRemoved() {
            assertAll("Committed removal must leave no lookup or cached discovery metadata",
                    () -> assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient), "The removed receiver's lookup must be deleted"),
                    () -> assertFalse(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(finalRecipient), "The removed receiver's URL must be evicted"),
                    () -> assertNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey),
                            "The removed receiver's endpoint metadata must be evicted"));
        }

        @Override
        public void close() {
            assertAll("Restore manual party-removal test state",
                    () -> multiDomainPModeProvider.removePartiesAndPersist(List.of(partyName)),
                    DynamicDiscoveryServiceTestIT.this::deleteAllFinalRecipients,
                    () -> {
                        if (lookupCacheKey != null) {
                            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, lookupCacheKey);
                        }
                    },
                    () -> domibusPropertyProvider.setBooleanProperty(DOMAIN, DOMIBUS_SECURITY_PROFILES_ACTIVE, originalProfilesActive),
                    () -> participantConfigurations.remove(finalRecipient),
                    () -> lookupCounter.remove(finalRecipient));
        }
    }

    /**
     * Resolves a sending UserMessage after Parties Save or a PMode upload. Parties Save removes the dynamic
     * receiver and its certificates; uploading raw PMode XML preserves the separately persisted dynamic party.
     * Parties Save must invalidate discovery metadata itself and force a fresh SMP lookup; PMode upload reuses it.
     */
    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    public void rediscoveryAfterManualPartyRemoval(boolean removeThroughPartyList, boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-party-removal", profilesActive)) {
            fixture.discoverReceiver();
            assertEquals(1, getLookupCounter(fixture.finalRecipient), "Initial discovery must execute one SMP lookup");
            assertNotNull(dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient));
            assertTrue(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(fixture.finalRecipient));
            assertNotNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey));
            final List<StoreEntry> entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

            if (removeThroughPartyList) {
                // Admin Console saves the party list after the user removes the dynamic receiver.
                final List<eu.domibus.api.party.Party> parties = partyService.getParties(null, null, null, null, null, 0, 1000);
                assertTrue(parties.removeIf(party -> fixture.partyName.equals(party.getName())));
                partyService.updateParties(parties, new HashMap<>());
                assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "The removed dynamic party must no longer be persisted");
                assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName), "The removed dynamic party must no longer be in PMode");
                assertAll("Parties Save must remove discovery metadata without manual cache eviction; profiles active: " + profilesActive,
                        () -> assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient),
                                "The removed dynamic party's lookup must no longer be persisted"),
                        () -> assertFalse(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(fixture.finalRecipient),
                                "The removed dynamic party's final-recipient URL must no longer be cached"),
                        () -> assertNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey),
                                "The removed dynamic party's endpoint metadata must no longer be cached"));
            } else {
                // A raw PMode file omits discovered parties; upload must retain their persisted configuration.
                pModeService.updatePModeFile(fixture.uploadedPmode, "Upload PMode without explicitly listing the discovered party");
                assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
                assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
                assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            }
            LOG.info("After party-list removal [{}], profiles active [{}]: SIGN alias [{}] present [{}], ENCRYPT alias [{}] present [{}], lookup present [{}]",
                    removeThroughPartyList, profilesActive,
                    fixture.signAlias, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias) != null,
                    fixture.encryptAlias, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias) != null,
                    dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient) != null);

            final UserMessage nextMessage = buildUserMessage(fixture.finalRecipient);
            nextMessage.setMessageId(UUID.randomUUID() + "@domibus.eu");
            final MessageExchangeConfiguration nextExchange;
            try {
                nextExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                        nextMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            } catch (EbMS3Exception exception) {
                LOG.info("Rediscovery failed after party-list removal [{}], profiles active [{}]",
                        removeThroughPartyList, profilesActive, exception);
                throw exception;
            }
            assertEquals(fixture.partyName, nextExchange.getReceiverParty());
            assertEquals(PARTY_NAME_20, nextMessage.getPartyInfo().getTo().getToPartyId().getValue());
            assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            assertEquals(fixture.partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getPartyName());
            assertEquals(removeThroughPartyList ? 2 : 1, getLookupCounter(fixture.finalRecipient),
                    "Parties Save must force a fresh SMP lookup; a PMode upload must reuse discovery metadata");
        }
    }

    /** Reuses the mixed-source discovery fixture to remove every lookup of one party through Parties Save. */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void manualPartyRemovalDeletesBothLookupSources(boolean profilesActive) throws Exception {
        try (MixedCleanupFixture fixture = new MixedCleanupFixture(profilesActive)) {
            fixture.discoverBothSources(!profilesActive);
            final int lookupCount = getLookupCounter(fixture.partyIdentifier);
            final List<eu.domibus.api.party.Party> parties = partyService.getParties(null, null, null, null, null, 0, 1000);
            assertTrue(parties.removeIf(party -> fixture.partyName.equals(party.getName())));

            partyService.updateParties(parties, new HashMap<>());

            assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient));
            assertNull(dynamicDiscoveryLookupDao.findByPartyToLookupKey(fixture.partyToLookupKey));
            assertNull(dynamicDiscoveryLookupService.getEndpointURL(fixture.finalRecipient));
            assertNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.partyToLookupKey));
            final MessageExchangeConfiguration exchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    fixture.buildPartyToMessage(), MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
            assertEquals(fixture.partyName, exchange.getReceiverParty());
            assertEquals(lookupCount + 1, getLookupCounter(fixture.partyIdentifier));
            assertEquals(fixture.partyToUrl, dynamicDiscoveryLookupService.getPartyToEndpointURL(fixture.partyToLookupKey));
            fixture.assertCertificatesPresent();
        }
    }

    /** Real broker emission and local execution of the peer handlers; this does not start a second node. */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void manualPartyRemovalSignalsDiscoveryCacheInvalidation(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-cache-signal", profilesActive)) {
            fixture.discoverReceiver();
            assertTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED));
            final Object endpoint = domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey);
            final String url = dynamicDiscoveryLookupService.getEndpointURL(fixture.finalRecipient);
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            final String selector = Command.COMMAND + " IN ('" + Command.DELETE_FINAL_RECIPIENTS_CACHE + "', '"
                    + Command.CLEAR_DYNAMIC_DISCOVERY_ENDPOINT_CACHE + "')";
            try (Connection connection = clusterJmsSender.getConnectionFactory().createConnection();
                 Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
                 MessageConsumer consumer = session.createConsumer(clusterCommandTopic, selector)) {
                connection.start();
                final TransactionTemplate transaction = new TransactionTemplate(partyRemovalTransactionManager);
                transaction.executeWithoutResult(status -> {
                    partyService.updateParties(parties, new HashMap<>());
                    try {
                        assertNull(consumer.receive(500), "Cache invalidation must not be broker-visible before database commit");
                    } catch (JMSException exception) {
                        throw new AssertionError("Cannot observe discovery invalidation before commit", exception);
                    }
                });
                assertNull(dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient));
                // Seed the stale state a peer still holds, then execute the actual emitted commands against it.
                dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().put(fixture.finalRecipient, url);
                domibusLocalCacheService.addEntryInCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey, endpoint);
                final Set<String> receivedCommands = new HashSet<>();
                for (int index = 0; index < 2; index++) {
                    final Message message = consumer.receive(5000);
                    assertNotNull(message, "Both discovery cache commands must be published after commit");
                    assertEquals(DOMAIN.getCode(), message.getStringProperty(MessageConstants.DOMAIN));
                    final String command = message.getStringProperty(Command.COMMAND);
                    assertTrue(receivedCommands.add(command), "Each invalidation command must be sent once");
                    if (dynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask.canHandle(command)) {
                        final String finalRecipients = message.getStringProperty(CommandProperty.FINAL_RECIPIENTS);
                        assertEquals(fixture.finalRecipient, finalRecipients);
                        dynamicDiscoveryDeleteFinalRecipientsFromCacheCommandTask.execute(Map.of(CommandProperty.FINAL_RECIPIENTS, finalRecipients));
                    } else {
                        assertTrue(dynamicDiscoveryClearEndpointCacheCommandTask.canHandle(command));
                        dynamicDiscoveryClearEndpointCacheCommandTask.execute(Map.of());
                    }
                }
                assertEquals(Set.of(Command.DELETE_FINAL_RECIPIENTS_CACHE, Command.CLEAR_DYNAMIC_DISCOVERY_ENDPOINT_CACHE), receivedCommands);
                assertFalse(dynamicDiscoveryLookupService.getFinalRecipientAccessPointUrls().containsKey(fixture.finalRecipient));
                assertNull(domibusLocalCacheService.getEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey));
                assertNull(consumer.receive(500), "Peer handlers must not rebroadcast invalidation");
            }
        }
    }

    /**
     * Rejects the first truststore persistence call while keeping discovery and the party-list transaction real.
     * Checks process-cache recovery before any getter can reload the PMode, then verifies unchanged certificates,
     * successful retry and rediscovery after endpoint-cache eviction.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void manualPartyRemovalPreservesStateWhenTruststoreWriteFails(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-truststore-write-failure", profilesActive)) {
            fixture.discoverReceiver();
            final List<StoreEntry> entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final byte[] persistedTruststore = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            final PModeArchiveInfo pmodeBeforeRemoval = pModeService.getCurrentPMode();
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();

            final DomibusConfigurationManagerSpi configurationProvider = Mockito.spy(DomibusConfigurationManagerSpiProvider.getConfigurationProvider());
            final IOException writeFailure = new IOException("EDELIVERY-17569: injected truststore write failure");
            Mockito.doThrow(new DomibusConfigurationManagerSpiException("Could not write truststore", writeFailure))
                    .when(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            // Fail only the file write; discovery, database transactions and the PMode update remain real.
            try (MockedStatic<DomibusConfigurationManagerSpiProvider> provider = Mockito.mockStatic(DomibusConfigurationManagerSpiProvider.class, Mockito.CALLS_REAL_METHODS)) {
                provider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(configurationProvider);
                final RuntimeException error = assertThrows(RuntimeException.class,
                        () -> partyService.updateParties(parties, new HashMap<>()));
                LOG.info("Expected truststore write failure during manual party removal; profiles active [{}]", profilesActive, error);
                assertSame(writeFailure, ExceptionUtils.throwableOfType(error, IOException.class),
                        "The rejection must originate from the injected truststore write failure");
                Mockito.verify(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            }

            assertTrue(isPartyPresentInTheResponderParties(fixture.partyName),
                    "Dynamic process caches must recover before any party lookup reloads the PMode");
            assertAll("A failed party-list save must retain the party owning the unchanged certificates",
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "The dynamic party must remain persisted"),
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName), "The dynamic party must remain in the loaded PMode"),
                    () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId(), "The failed save must not publish a new PMode version"),
                    () -> assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN), "In-memory certificates must remain unchanged"),
                    () -> assertArrayEquals(persistedTruststore, keystorePersistenceService.loadStore(truststoreInfo).getContent(), "Persisted certificates must remain unchanged"),
                    () -> assertEquals(fixture.partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getPartyName()));

            final List<eu.domibus.api.party.Party> retryParties = fixture.retainedParties();
            partyService.updateParties(retryParties, new HashMap<>());
            assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));

            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey);
            dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
            final UserMessage nextMessage = buildUserMessage(fixture.finalRecipient);
            nextMessage.setMessageId(UUID.randomUUID() + "@domibus.eu");
            final MessageExchangeConfiguration nextExchange = multiDomainPModeProvider.findUserMessageExchangeContext(
                    nextMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT);
            assertEquals(fixture.partyName, nextExchange.getReceiverParty());
            assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
        }
    }

    /**
     * Rejects commit after the truststore write succeeds. The explicit party-save transaction must report this
     * failure before releasing the domain's PMode lock and invalidate the uncommitted configuration. Checks cache
     * recovery before another getter can reload it; file-backed certificate restoration remains outside this contract.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void manualPartyRemovalRecoversPmodeCachesWhenCommitFails(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-commit-failure", profilesActive)) {
            fixture.discoverReceiver();
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final PModeArchiveInfo pmodeBeforeRemoval = pModeService.getCurrentPMode();
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();

            final DomibusConfigurationManagerSpi configurationProvider = Mockito.spy(DomibusConfigurationManagerSpiProvider.getConfigurationProvider());
            final IllegalStateException commitFailure = new IllegalStateException("EDELIVERY-17569: injected commit failure");
            // The truststore write succeeds inside the party-save transaction; the transaction then fails before commit,
            // after the transactional callback has completed but before updateParties returns.
            Mockito.doAnswer(invocation -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw commitFailure;
                    }
                });
                return invocation.callRealMethod();
            }).when(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            try (MockedStatic<DomibusConfigurationManagerSpiProvider> provider = Mockito.mockStatic(DomibusConfigurationManagerSpiProvider.class, Mockito.CALLS_REAL_METHODS)) {
                provider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(configurationProvider);
                final RuntimeException error = assertThrows(RuntimeException.class,
                        () -> partyService.updateParties(parties, new HashMap<>()));
                LOG.info("Expected commit failure during manual party removal; profiles active [{}]", profilesActive, error);
                assertSame(commitFailure, ExceptionUtils.throwableOfType(error, IllegalStateException.class),
                        "The rejection must originate from the injected commit failure");
                Mockito.verify(configurationProvider, Mockito.atLeastOnce()).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            }

            // The truststore file was already written, so certificate state is not asserted here.
            assertTrue(isPartyPresentInTheResponderParties(fixture.partyName),
                    "Dynamic process caches must recover after a commit failure, before any party lookup reloads the PMode");
            assertAll("A save whose commit failed must retain the rolled-back party in the database and the loaded PMode",
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "The dynamic party must remain persisted"),
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName), "The dynamic party must remain in the loaded PMode"),
                    () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId(), "The failed save must not publish a new PMode version"),
                    () -> assertEquals(fixture.partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getPartyName()));

            final List<eu.domibus.api.party.Party> retryParties = fixture.retainedParties();
            partyService.updateParties(retryParties, new HashMap<>());
            assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
        }
    }

    /**
     * Saves a static-party certificate upload together with dynamic-party removal. The variants allow both writes
     * or fail the upload/cleanup write, preserving the distinction between database rollback and completed file writes.
     * A successful retry must permit rediscovery with the original SIGN/ENCRYPT certificates.
     */
    @ParameterizedTest
    @CsvSource({"false,0", "true,0", "false,1", "true,1", "false,2", "true,2"})
    public void manualPartyRemovalOrdersUploadsBeforeDynamicCertificateCleanup(boolean profilesActive, int failingWrite) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-second-truststore-write-failure", profilesActive)) {
            fixture.discoverReceiver();
            final PartyCertificateUpdateScenario scenario = new PartyCertificateUpdateScenario(fixture);
            scenario.saveWithFailureAtWrite(failingWrite);
            scenario.assertUploadPrecedesCleanup();
            if (failingWrite > 0) {
                scenario.assertRolledBackPartyAndCertificates();
                scenario.assertTruststoreAfterFailure(failingWrite);
                partyService.updateParties(fixture.retainedParties(), scenario.uploadedCertificates);
            }
            scenario.assertSuccessfulRemoval();
            scenario.assertRediscoveryAfterCacheEviction();
        }
    }

    /**
     * Observes the real truststore writes of one Parties Save that uploads a static-party certificate and removes a
     * dynamic party. Keeping snapshots in this scenario makes the upload, cleanup, rollback and retry checks explicit.
     */
    private class PartyCertificateUpdateScenario {
        private final ManualPartyRemovalFixture fixture;
        private final List<StoreEntry> entriesBeforeRemoval;
        private final KeystorePersistenceInfo truststoreInfo;
        private final byte[] persistedTruststore;
        private final PModeArchiveInfo pmodeBeforeRemoval;
        private final byte[] persistedPmode;
        private final List<eu.domibus.api.party.Party> parties;
        private final X509Certificate uploadedCertificate;
        private final Map<String, String> uploadedCertificates;
        private final AtomicInteger truststoreWrites = new AtomicInteger();
        private final List<byte[]> completedWrites = new ArrayList<>();

        private PartyCertificateUpdateScenario(ManualPartyRemovalFixture fixture) throws Exception {
            this.fixture = fixture;
            entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            persistedTruststore = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            pmodeBeforeRemoval = pModeService.getCurrentPMode();
            persistedPmode = pModeService.getPModeFile(pmodeBeforeRemoval.getId());
            parties = partyService.getParties(null, null, null, null, null, 0, 1000);
            assertTrue(parties.removeIf(party -> fixture.partyName.equals(party.getName())));

            assertTrue(parties.stream().anyMatch(party -> "blue_gw".equals(party.getName()) && !party.isDynamic()));
            uploadedCertificate = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1756902), "CN=blue_gw,O=eDelivery,C=EU");
            uploadedCertificates = Map.of("blue_gw",
                    Base64.getEncoder().encodeToString(uploadedCertificate.getEncoded()));
            assertNotEquals(uploadedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, "blue_gw"));
        }

        /** Fails only the selected persistence call; earlier truststore writes really complete. */
        private void saveWithFailureAtWrite(int failingWrite) throws Exception {
            final DomibusConfigurationManagerSpi configurationProvider = Mockito.spy(DomibusConfigurationManagerSpiProvider.getConfigurationProvider());
            final IOException writeFailure = new IOException("EDELIVERY-17569: injected truststore failure at write " + failingWrite);
            // Keep real file writes before the selected failure: upload first, dynamic cleanup second.
            Mockito.doAnswer(invocation -> {
                if (truststoreWrites.incrementAndGet() == failingWrite) {
                    throw new DomibusConfigurationManagerSpiException("Could not persist truststore changes at write " + failingWrite, writeFailure);
                }
                final Object result = invocation.callRealMethod();
                completedWrites.add(keystorePersistenceService.loadStore(truststoreInfo).getContent());
                return result;
            }).when(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            try (MockedStatic<DomibusConfigurationManagerSpiProvider> provider = Mockito.mockStatic(DomibusConfigurationManagerSpiProvider.class, Mockito.CALLS_REAL_METHODS)) {
                provider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(configurationProvider);
                if (failingWrite > 0) {
                    final RuntimeException error = assertThrows(RuntimeException.class,
                            () -> partyService.updateParties(parties, uploadedCertificates));
                    LOG.info("Expected truststore failure during manual party removal; profiles [{}], failed write [{}]", fixture.profilesActive, failingWrite, error);
                    assertSame(writeFailure, ExceptionUtils.throwableOfType(error, IOException.class),
                            "The rejection must originate from the injected truststore write failure");
                } else {
                    partyService.updateParties(parties, uploadedCertificates);
                }
                Mockito.verify(configurationProvider, Mockito.times(failingWrite > 0 ? failingWrite : 2)).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));
            }
            assertEquals(failingWrite > 0 ? failingWrite : 2, truststoreWrites.get());
            assertEquals(failingWrite > 0 ? failingWrite - 1 : 2, completedWrites.size());
        }

        /** Checks that the uploaded static-party certificate is persisted before either dynamic certificate is removed. */
        private void assertUploadPrecedesCleanup() throws Exception {
            if (!completedWrites.isEmpty()) {
                final KeyStore storeAfterUpload = KeyStore.getInstance(truststoreInfo.getType());
                try (InputStream content = new ByteArrayInputStream(completedWrites.get(0))) {
                    storeAfterUpload.load(content, truststoreInfo.getPassword().toCharArray());
                }
                assertEquals(uploadedCertificate, storeAfterUpload.getCertificate("blue_gw"));
                assertEquals(fixture.signCertificate, storeAfterUpload.getCertificate(fixture.signAlias), "The upload must finish before SIGN cleanup");
                assertEquals(fixture.encryptCertificate, storeAfterUpload.getCertificate(fixture.encryptAlias), "The upload must finish before ENCRYPT cleanup");
            }
        }

        /** Checks the process cache before a PMode getter can hide stale references by reloading configuration. */
        private void assertRolledBackPartyAndCertificates() throws Exception {
            assertTrue(isPartyPresentInTheResponderParties(fixture.partyName),
                    "Dynamic process caches must recover before any party lookup reloads the PMode");
            assertAll("A failed upload or cleanup must retain the dynamic party and its certificates",
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName)),
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)),
                    () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId()),
                    () -> assertArrayEquals(persistedPmode, pModeService.getPModeFile(pmodeBeforeRemoval.getId())),
                    () -> assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias)),
                    () -> assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias)),
                    () -> assertEquals(fixture.partyName, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getPartyName()));
        }

        /** Distinguishes an unchanged truststore from the accepted case where an earlier upload survives database rollback. */
        private void assertTruststoreAfterFailure(int failingWrite) throws Exception {
            final byte[] truststoreAfterFailure = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            final KeyStore persistedAfterFailure = KeyStore.getInstance(truststoreInfo.getType());
            try (InputStream content = new ByteArrayInputStream(truststoreAfterFailure)) {
                persistedAfterFailure.load(content, truststoreInfo.getPassword().toCharArray());
            }
            assertEquals(fixture.signCertificate, persistedAfterFailure.getCertificate(fixture.signAlias));
            assertEquals(fixture.encryptCertificate, persistedAfterFailure.getCertificate(fixture.encryptAlias));
            if (failingWrite == 1) {
                assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
                assertArrayEquals(persistedTruststore, truststoreAfterFailure);
            } else {
                // Accepted release limit: DB rollback does not undo the completed upload.
                assertEquals(uploadedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, "blue_gw"));
                assertEquals(uploadedCertificate, persistedAfterFailure.getCertificate("blue_gw"));
                assertArrayEquals(completedWrites.get(0), truststoreAfterFailure);
                assertEquals(entriesBeforeRemoval.stream().filter(entry -> !"blue_gw".equals(entry.getName())).collect(Collectors.toList()),
                        multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN).stream()
                                .filter(entry -> !"blue_gw".equals(entry.getName())).collect(Collectors.toList()));
            }
        }

        /** Checks the saved PMode and both the in-memory and persisted certificate stores after success or retry. */
        private void assertSuccessfulRemoval() throws Exception {
            assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
            assertNotEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId());
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            assertEquals(uploadedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, "blue_gw"));
            final KeyStore persistedStore = KeyStore.getInstance(truststoreInfo.getType());
            try (InputStream content = new ByteArrayInputStream(keystorePersistenceService.loadStore(truststoreInfo).getContent())) {
                persistedStore.load(content, truststoreInfo.getPassword().toCharArray());
            }
            assertNull(persistedStore.getCertificate(fixture.signAlias));
            assertNull(persistedStore.getCertificate(fixture.encryptAlias));
            assertEquals(uploadedCertificate, persistedStore.getCertificate("blue_gw"));
        }

        /** Forces a new endpoint lookup and verifies recreation of the dynamic SIGN/ENCRYPT certificates. */
        private void assertRediscoveryAfterCacheEviction() throws Exception {
            domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey);
            dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
            final UserMessage nextMessage = buildUserMessage(fixture.finalRecipient);
            nextMessage.setMessageId(UUID.randomUUID() + "@domibus.eu");
            assertEquals(fixture.partyName, multiDomainPModeProvider.findUserMessageExchangeContext(nextMessage, MSHRole.SENDING,
                    ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT).getReceiverParty());
            assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            assertEquals(uploadedCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, "blue_gw"));
        }

    }

    /**
     * Removes the discovery lookup or replaces SIGN before Parties Save. Existing aliases must block deletion;
     * absent aliases must permit removal and rediscovery. Rejection preserves PMode, party and truststore state.
     */
    @ParameterizedTest
    @CsvSource({"false,false,false", "false,true,false", "true,false,false", "true,true,false",
            "false,false,true", "false,true,true", "true,false,true", "true,true,true"})
    public void manualPartyRemovalRequiresEvidenceForPresentCertificates(boolean profilesActive,
                                                                         boolean removeLookup,
                                                                         boolean certificatesAbsent) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-unverified-certificate", profilesActive)) {
            fixture.discoverReceiver();
            if (removeLookup) {
                deleteAllFinalRecipients();
            } else {
                final X509Certificate replacement = pkiUtil.createCertificateWithSubject(
                        BigInteger.valueOf(1739203), "CN=manually-replaced,O=eDelivery,C=EU");
                multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, replacement, fixture.signAlias, true);
            }
            if (certificatesAbsent) {
                multiDomainCertificateProvider.removeCertificatesFromTrustStore(DOMAIN,
                        profilesActive ? List.of(fixture.signAlias, fixture.encryptAlias) : List.of(fixture.signAlias));
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            }
            final List<StoreEntry> entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final byte[] persistedTruststore = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            final PModeArchiveInfo pmodeBeforeRemoval = pModeService.getCurrentPMode();
            final byte[] persistedPmode = pModeService.getPModeFile(pmodeBeforeRemoval.getId());
            final DynamicDiscoveryLookupEntity lookupBeforeRemoval = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient);
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            if (certificatesAbsent) {
                partyService.updateParties(parties, new HashMap<>());
                assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
                assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
                assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));

                final UserMessage nextMessage = buildUserMessage(fixture.finalRecipient);
                nextMessage.setMessageId(UUID.randomUUID() + "@domibus.eu");
                assertEquals(fixture.partyName, multiDomainPModeProvider.findUserMessageExchangeContext(nextMessage, MSHRole.SENDING,
                        ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT).getReceiverParty());
                assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
                assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
                assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            } else {
                final PModeValidationException error = assertThrows(PModeValidationException.class,
                        () -> partyService.updateParties(parties, new HashMap<>()));
                LOG.info("Expected rejection of party removal with unverified certificates; profiles [{}], lookup removed [{}]",
                        profilesActive, removeLookup, error);
                final String issues = error.getIssues().stream().map(issue -> issue.getMessage()).collect(Collectors.joining("\n"));
                assertTrue(issues.contains("Cannot delete dynamic party [" + fixture.partyName + "]"), issues);
                assertTrue(issues.contains(fixture.signAlias), issues);
                assertTrue(issues.contains(fixture.encryptAlias), issues);
                assertTrue(issues.contains(removeLookup ? "no recorded dynamic-discovery SIGN fingerprint"
                        : "does not match any recorded dynamic-discovery SIGN fingerprint"), issues);
                assertTrue(error.getMessage().contains("No changes were saved"), error.getMessage());
                assertTrue(isPartyPresentInTheResponderParties(fixture.partyName));
                assertAll("Rejected deletion must preserve party, PMode, discovery evidence and certificates",
                        () -> assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName)),
                        () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)),
                        () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId()),
                        () -> assertArrayEquals(persistedPmode, pModeService.getPModeFile(pmodeBeforeRemoval.getId())),
                        () -> assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN)),
                        () -> assertArrayEquals(persistedTruststore, keystorePersistenceService.loadStore(truststoreInfo).getContent()));
                final DynamicDiscoveryLookupEntity lookupAfterRemoval = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient);
                if (removeLookup) {
                    assertNull(lookupAfterRemoval);
                } else {
                    assertNotNull(lookupAfterRemoval);
                    assertEquals(lookupBeforeRemoval.getFingerprint(), lookupAfterRemoval.getFingerprint());
                    assertEquals(fixture.partyName, lookupAfterRemoval.getPartyName());
                }
            }
        }
    }

    @Test
    public void manualPartyRemovalRejectsReplacedSignCertificate() throws Exception {
        assertManualPartyRemovalRejectsReplacedPurposeCertificate(CertificatePurpose.SIGN);
    }

    @Test
    @Disabled("EDELIVERY-17618 (deferred from EDELIVERY-17569): independent ENCRYPT ownership evidence; retain deletion with distinct SIGN/ENCRYPT")
    public void manualPartyRemovalRejectsReplacedEncryptCertificate() throws Exception {
        assertManualPartyRemovalRejectsReplacedPurposeCertificate(CertificatePurpose.ENCRYPT);
    }

    /**
     * Replaces exactly one security-profile certificate after discovery without changing the recorded SIGN fingerprint.
     * The SIGN control remains active; the ENCRYPT case documents a deferred restriction. Both retain the desired
     * rejection and unchanged-state assertions instead of accepting deletion of the replacement certificate.
     */
    private void assertManualPartyRemovalRejectsReplacedPurposeCertificate(CertificatePurpose replacedPurpose) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:manual-removal-replaced-purpose", true)) {
            fixture.discoverReceiver();
            final DynamicDiscoveryLookupEntity lookupBeforeRemoval = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient);
            assertNotNull(lookupBeforeRemoval);
            final String recordedFingerprint = lookupBeforeRemoval.getFingerprint();
            final String replacedAlias = securityProfileService.getCertificateAliasForPurpose(fixture.partyName, fixture.configuration, replacedPurpose);
            final X509Certificate replacement = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1756904), "CN=manually-replaced-purpose,O=eDelivery,C=EU");
            assertNotEquals(fixture.signCertificate, replacement);
            assertNotEquals(fixture.encryptCertificate, replacement);
            multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, replacement, replacedAlias, true);
            final X509Certificate expectedSign = replacedPurpose == CertificatePurpose.SIGN ? replacement : fixture.signCertificate;
            final X509Certificate expectedEncrypt = replacedPurpose == CertificatePurpose.ENCRYPT ? replacement : fixture.encryptCertificate;
            assertEquals(expectedSign, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertEquals(expectedEncrypt, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
            assertEquals(recordedFingerprint, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getFingerprint());

            final List<StoreEntry> entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final byte[] persistedTruststore = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            final PModeArchiveInfo pmodeBeforeRemoval = pModeService.getCurrentPMode();
            final byte[] persistedPmode = pModeService.getPModeFile(pmodeBeforeRemoval.getId());
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();

            PModeValidationException rejection = null;
            try {
                partyService.updateParties(parties, new HashMap<>());
            } catch (PModeValidationException error) {
                LOG.info("Expected rejection after replacing discovery certificate purpose [{}], alias [{}]", replacedPurpose, replacedAlias, error);
                rejection = error;
                final String issues = error.getIssues().stream().map(issue -> issue.getMessage()).collect(Collectors.joining("\n"));
                assertTrue(issues.contains("Cannot delete dynamic party [" + fixture.partyName + "]"), issues);
                assertTrue(issues.contains(replacedAlias), issues);
                assertTrue(error.getMessage().contains("No changes were saved"), error.getMessage());
            }
            final PModeValidationException actualRejection = rejection;
            LOG.info("Removal after replacing purpose [{}]: rejected [{}], dynamic party persisted [{}], SIGN present [{}], ENCRYPT present [{}]",
                    replacedPurpose, actualRejection != null, dynamicPartyDao.findDynamicParty(fixture.partyName) != null,
                    multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias) != null,
                    multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias) != null);
            assertAll("Replacing either discovery certificate purpose must reject deletion without changing state",
                    () -> assertNotNull(actualRejection, "Deletion must reject the manually replaced " + replacedPurpose + " certificate"),
                    () -> assertTrue(isPartyPresentInTheResponderParties(fixture.partyName), "Dynamic process membership must remain unchanged"),
                    () -> assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "The dynamic party must remain persisted"),
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)),
                    () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId(), "No new PMode must be saved"),
                    () -> assertArrayEquals(persistedPmode, pModeService.getPModeFile(pmodeBeforeRemoval.getId())),
                    () -> assertEquals(expectedSign, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias)),
                    () -> assertEquals(expectedEncrypt, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias)),
                    () -> assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN)),
                    () -> assertArrayEquals(persistedTruststore, keystorePersistenceService.loadStore(truststoreInfo).getContent()),
                    () -> assertEquals(recordedFingerprint, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getFingerprint()));
        }
    }

    /**
     * Exercises the ext API boundary for a persisted dynamic party. Rejection must explain the Parties Save path
     * and preserve the party, PMode, process associations, discovery record and both certificate-store representations.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void extApiRejectsDynamicPartyRemovalWithoutChangingState(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:ext-api-removal", profilesActive)) {
            fixture.discoverReceiver();
            final DynamicParty partyBeforeRemoval = dynamicPartyDao.findDynamicParty(fixture.partyName);
            assertNotNull(partyBeforeRemoval);
            final List<Map<String, Object>> partyRows = readPartyRows("test_domain1", fixture.partyName);
            final Map<String, List<String>> processAssociations = captureProcessPartyAssociations();
            final List<StoreEntry> entriesBeforeRemoval = new ArrayList<>(multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN));
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final byte[] persistedTruststore = keystorePersistenceService.loadStore(truststoreInfo).getContent();
            final PModeArchiveInfo pmodeBeforeRemoval = pModeService.getCurrentPMode();
            final byte[] persistedPmode = pModeService.getPModeFile(pmodeBeforeRemoval.getId());
            final DynamicDiscoveryLookupEntity lookupBeforeRemoval = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient);
            assertNotNull(lookupBeforeRemoval);

            final MvcResult result = resourceTestingHelper.getMockMvc().perform(delete("/ext/party")
                            .param("partyName", fixture.partyName)
                            .with(httpBasic(TEST_ADMIN_USERNAME, TEST_ADMIN_PASSWORD))
                            .with(csrfCookie()))
                    .andExpect(status().isBadRequest())
                    .andReturn();
            final PartyExtServiceException error = assertInstanceOf(PartyExtServiceException.class, result.getResolvedException());
            final PModeException cause = assertInstanceOf(PModeException.class, error.getCause());
            LOG.info("Expected ext API rejection of dynamic party removal; profiles [{}]", profilesActive, error);
            assertEquals(DomibusCoreErrorCode.DOM_003, cause.getError());
            for (String rejectionMessage : List.of(cause.getMessage(), result.getResponse().getContentAsString())) {
                assertTrue(rejectionMessage.contains(fixture.partyName), rejectionMessage);
                assertTrue(rejectionMessage.toLowerCase(Locale.ROOT).contains("dynamic party"), rejectionMessage);
                assertTrue(rejectionMessage.contains("Parties"), rejectionMessage);
                assertTrue(rejectionMessage.contains("Save"), rejectionMessage);
                assertFalse(rejectionMessage.toLowerCase(Locale.ROOT).contains("not found"), rejectionMessage);
            }

            assertTrue(isPartyPresentInTheResponderParties(fixture.partyName));
            final DynamicParty partyAfterRemoval = dynamicPartyDao.findDynamicParty(fixture.partyName);
            assertNotNull(partyAfterRemoval);
            assertAll("Ext API rejection must preserve party, PMode and certificates",
                    () -> assertEquals(partyBeforeRemoval.getEntityId(), partyAfterRemoval.getEntityId()),
                    () -> assertEquals(partyBeforeRemoval.getEndpoint(), partyAfterRemoval.getEndpoint()),
                    () -> assertEquals(partyBeforeRemoval.getSecurityProfile(), partyAfterRemoval.getSecurityProfile()),
                    () -> assertEquals(partyRows, readPartyRows("test_domain1", fixture.partyName)),
                    () -> assertEquals(processAssociations, captureProcessPartyAssociations()),
                    () -> assertNotNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)),
                    () -> assertEquals(pmodeBeforeRemoval.getId(), pModeService.getCurrentPMode().getId()),
                    () -> assertArrayEquals(persistedPmode, pModeService.getPModeFile(pmodeBeforeRemoval.getId())),
                    () -> assertEquals(entriesBeforeRemoval, multiDomainCertificateProvider.getTrustStoreEntries(DOMAIN)),
                    () -> assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias)),
                    () -> assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias)),
                    () -> assertArrayEquals(persistedTruststore, keystorePersistenceService.loadStore(truststoreInfo).getContent()));
            final DynamicDiscoveryLookupEntity lookupAfterRemoval = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient);
            assertNotNull(lookupAfterRemoval);
            assertEquals(lookupBeforeRemoval.getFingerprint(), lookupAfterRemoval.getFingerprint());
            assertEquals(fixture.partyName, lookupAfterRemoval.getPartyName());
        }
    }

    /**
     * Observes RELOAD_PMODE through a separate consumer on the real local broker while an independent database
     * transaction reads the party and PMode. The observation occurs at the truststore-write boundary before the
     * party-list transaction completes; this covers local Tomcat transaction wiring, not a deployed cluster.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void manualPartyRemovalPublishesReloadOnlyAfterCommit(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:party-removal-cluster-commit", profilesActive)) {
            fixture.discoverReceiver();
            assertTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DEPLOYMENT_CLUSTERED));
            assertInstanceOf(JpaTransactionManager.class, partyRemovalTransactionManager);
            assertTrue(clusterJmsSender.isSessionTransacted());
            final long originalPmodeId = pModeService.getCurrentPMode().getId();
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            final TransactionTemplate independentTransaction = new TransactionTemplate(partyRemovalTransactionManager);
            independentTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            independentTransaction.setReadOnly(true);
            record RemovalObservation(boolean transactionActive, boolean jmsResourceBound,
                                      boolean partyPresent, long pmodeId, Message signal) { }
            final List<RemovalObservation> observations = new ArrayList<>();
            final DomibusConfigurationManagerSpi configurationProvider = Mockito.spy(DomibusConfigurationManagerSpiProvider.getConfigurationProvider());

            // Subscribe after setup. Use the real broker and a separate non-transacted consumer session.
            try (Connection connection = clusterJmsSender.getConnectionFactory().createConnection();
                 Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
                 MessageConsumer consumer = session.createConsumer(clusterCommandTopic,
                         Command.COMMAND + " = '" + Command.RELOAD_PMODE + "'");
                 MockedStatic<DomibusConfigurationManagerSpiProvider> provider = Mockito.mockStatic(
                         DomibusConfigurationManagerSpiProvider.class, Mockito.CALLS_REAL_METHODS)) {
                connection.start();
                provider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(configurationProvider);
                // This file boundary follows signalPModeUpdate but precedes the party-save commit.
                Mockito.doAnswer(invocation -> {
                    final boolean transactionActive = TransactionSynchronizationManager.isActualTransactionActive();
                    final boolean jmsResourceBound = TransactionSynchronizationManager.hasResource(clusterJmsSender.getConnectionFactory());
                    final Message earlySignal = consumer.receive(500);
                    final RemovalObservation observation = independentTransaction.execute(status -> new RemovalObservation(
                            transactionActive, jmsResourceBound, dynamicPartyDao.findDynamicParty(fixture.partyName) != null,
                            pModeService.getCurrentPMode().getId(), earlySignal));
                    observations.add(observation);
                    LOG.info("Party removal before truststore write; profiles [{}], observation [{}]", profilesActive, observation);
                    return invocation.callRealMethod();
                }).when(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreInfo.getFileLocation().equals(resource.getLocation())));

                partyService.updateParties(parties, new HashMap<>());

                assertEquals(1, observations.size(), "The probe must run at the actual truststore write");
                final RemovalObservation beforeCommit = observations.getFirst();
                assertTrue(beforeCommit.transactionActive(), "The probe must observe the open party-save transaction");
                assertTrue(beforeCommit.partyPresent(), "An independent transaction must still see the uncommitted deletion's original party");
                assertEquals(originalPmodeId, beforeCommit.pmodeId(), "An independent transaction must still see the committed old PMode");
                assertNull(beforeCommit.signal(), "RELOAD_PMODE must not be broker-visible while peers can still read the old party and PMode");
                final Message committedSignal = consumer.receive(5000);
                assertNotNull(committedSignal, "The real broker must deliver RELOAD_PMODE after successful save");
                assertEquals(Command.RELOAD_PMODE, committedSignal.getStringProperty(Command.COMMAND));
                independentTransaction.executeWithoutResult(status -> {
                    assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "A peer transaction after notification must see the deleted party");
                    assertNotEquals(originalPmodeId, pModeService.getCurrentPMode().getId());
                });
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
                LOG.info("Received RELOAD_PMODE after party-save commit; profiles [{}], JMS resource bound before commit [{}]",
                        profilesActive, beforeCommit.jmsResourceBound());
            }
        }
    }

    /**
     * Overlaps two Parties Save commands for the same dynamic receiver. The first command has refreshed the
     * shared PMode from uncommitted changes and then fails before writing the truststore. A second successful
     * command must still remove the receiver and its certificates after the first transaction rolls back.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void concurrentPartyRemovalMustNotUseAnotherSavesUncommittedPmode(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:concurrent-party-removal", profilesActive)) {
            fixture.discoverReceiver();
            fixture.assertDiscoveryMetadataPresent(1);
            final List<eu.domibus.api.party.Party> firstParties = fixture.retainedParties();
            final List<eu.domibus.api.party.Party> secondParties = fixture.retainedParties();
            final long originalPmodeId = pModeService.getCurrentPMode().getId();
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            try (ConcurrentPartyRemovalProbe probe = new ConcurrentPartyRemovalProbe(truststoreInfo.getFileLocation())) {
                final CompletableFuture<RuntimeException> firstSave = submitConcurrentPartyOperation(() -> probe.failFirstSave(firstParties));
                CompletableFuture<List<ValidationIssue>> secondSave = null;
                try {
                    assertTrue(probe.firstWriteReached.await(30, TimeUnit.SECONDS), "First save must reach the real truststore write boundary");
                    assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "Another transaction still sees the committed party");
                    assertEquals(originalPmodeId, pModeService.getCurrentPMode().getId());
                    secondSave = probe.submitCompetingOperation(() -> partyService.updateParties(secondParties, new HashMap<>()));
                    probe.awaitCompetingOperationBlocked();
                    probe.releaseFirstWrite.countDown();
                    final RuntimeException firstFailure = firstSave.get(30, TimeUnit.SECONDS);
                    assertSame(probe.writeFailure, ExceptionUtils.throwableOfType(firstFailure, IOException.class));
                    secondSave.get(30, TimeUnit.SECONDS);
                    assertNotEquals(originalPmodeId, pModeService.getCurrentPMode().getId(), "The second save must really commit");
                    fixture.assertDiscoveryMetadataRemoved();

                    final boolean cachedPartyPresent = isPartyPresentInTheResponderParties(fixture.partyName);
                    LOG.info("Concurrent Parties Save after rollback; profiles [{}], cached receiver remains [{}], persisted party remains [{}]",
                            profilesActive, cachedPartyPresent,
                            dynamicPartyDao.findDynamicParty(fixture.partyName) != null);
                    assertAll("A successful concurrent Parties Save must remove the requested dynamic receiver",
                            () -> assertFalse(cachedPartyPresent, "Dynamic process cache must not retain the removed receiver"),
                            () -> assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName), "Committed dynamic party must be removed"),
                            () -> assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName), "Loaded PMode must not retain the receiver"),
                            () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias), "SIGN certificate must be removed"),
                            () -> assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias), "ENCRYPT certificate must be removed"));
                } finally {
                    probe.releaseFirstWrite.countDown();
                    firstSave.get(30, TimeUnit.SECONDS);
                    if (secondSave != null) {
                        secondSave.get(30, TimeUnit.SECONDS);
                    }
                }
            }
        }
    }

    /**
     * Overlaps two requests to remove the same dynamic receiver while the first save is still uncommitted.
     * The second command must wait on the domain's PMode lock and then commit without undoing the first removal
     * in the PMode, dynamic-party table, process cache or persisted truststore.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void concurrentSuccessfulPartyRemovalKeepsCommittedState(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:concurrent-successful-removal", profilesActive)) {
            fixture.discoverReceiver();
            fixture.assertDiscoveryMetadataPresent(1);
            final List<eu.domibus.api.party.Party> firstParties = fixture.retainedParties();
            final List<eu.domibus.api.party.Party> secondParties = fixture.retainedParties();
            final long originalPmodeId = pModeService.getCurrentPMode().getId();
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            try (ConcurrentPartyRemovalProbe probe = new ConcurrentPartyRemovalProbe(truststoreInfo.getFileLocation(), false)) {
                final CompletableFuture<List<ValidationIssue>> firstSave = submitConcurrentPartyOperation(() -> probe.saveFirst(firstParties));
                CompletableFuture<List<ValidationIssue>> secondSave = null;
                try {
                    assertTrue(probe.firstWriteReached.await(30, TimeUnit.SECONDS), "First save must pause before the physical truststore write");
                    secondSave = probe.submitCompetingOperation(() -> partyService.updateParties(secondParties, new HashMap<>()));
                    probe.awaitCompetingOperationBlocked();
                } finally {
                    probe.releaseFirstWrite.countDown();
                    firstSave.get(30, TimeUnit.SECONDS);
                    if (secondSave != null) {
                        secondSave.get(30, TimeUnit.SECONDS);
                        LOG.info("Concurrent removals; profiles [{}], both saves committed after serialization", profilesActive);
                    }
                }

                fixture.assertDiscoveryMetadataRemoved();
                assertNotEquals(originalPmodeId, pModeService.getCurrentPMode().getId());
                assertFalse(isPartyPresentInTheResponderParties(fixture.partyName), "Process cache must reflect the committed removal before any PMode reload");
                assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
                assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
                multiDomainCertificateProvider.resetTrustStore(DOMAIN);
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias), "Persisted SIGN certificate must be removed");
                assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias), "Persisted ENCRYPT certificate must be removed");
            }
        }
    }

    /**
     * Starts sending PMode resolution while Parties Save has removed the receiver only in its transaction/cache.
     * Registration must wait on the same domain lock until the save commits, then retain a usable receiver and
     * purpose certificates. The original interleaving failed at a PartyIdType foreign key and left a cached ghost.
     * Endpoint metadata starts warm or explicitly evicted; Parties Save must force a fresh lookup in either case.
     */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    public void concurrentDiscoveryAndPartyRemovalKeepConsistentReceiver(boolean profilesActive, boolean evictCache) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:concurrent-removal-discovery", profilesActive)) {
            fixture.discoverReceiver();
            fixture.assertDiscoveryMetadataPresent(1);
            final long originalLookupId = dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getEntityId();
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            if (evictCache) {
                domibusLocalCacheService.evictEntryFromCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT, fixture.lookupCacheKey);
                dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
            }
            final UserMessage message = buildUserMessage(fixture.finalRecipient);
            message.setMessageId(UUID.randomUUID() + "@domibus.eu");
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            try (ConcurrentPartyRemovalProbe probe = new ConcurrentPartyRemovalProbe(truststoreInfo.getFileLocation(), false)) {
                final CompletableFuture<List<ValidationIssue>> save = submitConcurrentPartyOperation(() -> probe.saveFirst(parties));
                CompletableFuture<ConcurrentDiscoveryOutcome> discovery = null;
                try {
                    assertTrue(probe.firstWriteReached.await(30, TimeUnit.SECONDS), "Save must pause before writing the truststore");
                    discovery = probe.submitCompetingOperation(() -> resolveConcurrentMessage(message));
                    probe.awaitCompetingOperationBlocked();
                } finally {
                    probe.releaseFirstWrite.countDown();
                    save.get(30, TimeUnit.SECONDS);
                    if (discovery != null) {
                        final ConcurrentDiscoveryOutcome outcome = discovery.get(30, TimeUnit.SECONDS);
                        assertConcurrentDiscoveryState(fixture, outcome, profilesActive, evictCache);
                        assertNotEquals(originalLookupId, dynamicDiscoveryLookupDao.findByFinalRecipient(fixture.finalRecipient).getEntityId(),
                                "Discovery after committed removal must create a new lookup row");
                    }
                }
            }
        }
    }

    /**
     * Replaces a certificate while manual cleanup is paused after its final fingerprint check. An unprotected
     * writer completes before deletion resumes and exposes the regression; a protected writer waits for deletion
     * and then persists the replacement. Covers legacy/profile aliases with both Java and database crypto locks.
     */
    @ParameterizedTest
    @CsvSource({"false,SIGN,false", "true,SIGN,false", "true,ENCRYPT,false", "false,SIGN,true", "true,SIGN,true", "true,ENCRYPT,true"})
    public void manualPartyRemovalPreservesCertificateReplacedAfterFingerprintCheck(boolean profilesActive,
                                                                                  CertificatePurpose replacedPurpose,
                                                                                  boolean clustered) throws Exception {
        assertConcurrentCertificateReplacement(profilesActive, replacedPurpose, clustered, true);
    }

    /** A replacement completed after initial capture must be detected by the final check and retained. */
    @ParameterizedTest
    @CsvSource({"false,SIGN,false", "true,SIGN,false", "true,ENCRYPT,false", "false,SIGN,true", "true,SIGN,true", "true,ENCRYPT,true"})
    public void manualPartyRemovalPreservesCertificateReplacedBeforeFinalCheck(boolean profilesActive,
                                                                             CertificatePurpose replacedPurpose,
                                                                             boolean clustered) throws Exception {
        assertConcurrentCertificateReplacement(profilesActive, replacedPurpose, clustered, false);
    }

    /** Uses real domain transactions and crypto persistence; only the interleaving is controlled. */
    private void assertConcurrentCertificateReplacement(boolean profilesActive, CertificatePurpose replacedPurpose,
                                                        boolean clustered, boolean afterFinalCheck) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:concurrent-certificate-replacement", profilesActive)) {
            fixture.discoverReceiver();
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            final long originalPmodeId = pModeService.getCurrentPMode().getId();
            final String replacedAlias = securityProfileService.getCertificateAliasForPurpose(fixture.partyName, fixture.configuration, replacedPurpose);
            final X509Certificate replacement = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1756905), "CN=concurrent-replacement,O=eDelivery,C=EU");
            assertNotEquals(fixture.signCertificate, replacement);
            assertNotEquals(fixture.encryptCertificate, replacement);
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();

            try (VerifiedCertificateRemovalProbe probe = new VerifiedCertificateRemovalProbe(replacedAlias, clustered, afterFinalCheck)) {
                final CompletableFuture<List<ValidationIssue>> save = submitConcurrentPartyOperation(() -> probe.saveParties(parties));
                CompletableFuture<Boolean> upload = null;
                try {
                    assertTrue(probe.checkReached.await(30, TimeUnit.SECONDS), "Save must reach the requested fingerprint-check boundary");
                    upload = probe.replaceCertificate(replacement, replacedAlias);
                    probe.awaitUploadCompletedOrBlocked(upload);
                    if (!afterFinalCheck) {
                        assertTrue(upload.isDone(), "The replacement must complete before the final fingerprint check");
                    }
                    if (upload.isDone()) {
                        assertTrue(upload.get(30, TimeUnit.SECONDS));
                        assertEquals(replacement, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, replacedAlias));
                        assertEquals(replacement, readPersistedPartyRemovalTruststore(truststoreInfo).getCertificate(replacedAlias),
                                "The replacement must really reach the truststore file before deletion resumes");
                    }
                } finally {
                    probe.resumeDeletion.countDown();
                    save.get(30, TimeUnit.SECONDS);
                    if (upload != null) {
                        assertTrue(upload.get(30, TimeUnit.SECONDS));
                    }
                }
                assertEquals(1, probe.observations.get(), "The probe must pause exactly one certificate check");
            }

            final boolean cachedReceiverPresent = isPartyPresentInTheResponderParties(fixture.partyName);
            final X509Certificate certificateAfterRemoval = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, replacedAlias);
            final KeyStore persistedTruststore = readPersistedPartyRemovalTruststore(truststoreInfo);
            LOG.info("Concurrent certificate replacement; profiles [{}], purpose [{}], clustered [{}], after final check [{}], alias [{}], present in memory [{}], present on disk [{}], party persisted [{}]",
                    profilesActive, replacedPurpose, clustered, afterFinalCheck, replacedAlias, certificateAfterRemoval != null,
                    persistedTruststore.containsAlias(replacedAlias), dynamicPartyDao.findDynamicParty(fixture.partyName) != null);
            assertAll("Successful party removal must preserve the concurrently replaced certificate",
                    () -> assertEquals(replacement, certificateAfterRemoval, "The replacement must remain in the loaded truststore"),
                    () -> assertEquals(replacement, persistedTruststore.getCertificate(replacedAlias), "The replacement must remain in the persisted truststore"),
                    () -> assertFalse(cachedReceiverPresent),
                    () -> assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName)),
                    () -> assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)),
                    () -> assertNotEquals(originalPmodeId, pModeService.getCurrentPMode().getId()));
        }
    }

    /**
     * A peer commits a replacement to the shared truststore while Parties Save still sees the old certificate.
     * Two real crypto instances have independent Merlin stores; the received RELOAD_TRUSTSTORE command is held
     * until after Save. This isolates delayed cache refresh without overlapping writes or two deployed servers.
     */
    @ParameterizedTest
    @CsvSource({"false,SIGN", "true,SIGN", "true,ENCRYPT"})
    public void manualPartyRemovalPreservesPeerReplacementBeforeTruststoreReload(boolean profilesActive,
                                                                                CertificatePurpose replacedPurpose) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:peer-truststore-replacement", profilesActive)) {
            fixture.discoverReceiver();
            assertTrue(domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_DEPLOYMENT_CLUSTERED));
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            final String replacedAlias = securityProfileService.getCertificateAliasForPurpose(fixture.partyName, fixture.configuration, replacedPurpose);
            final X509Certificate original = replacedPurpose == CertificatePurpose.SIGN ? fixture.signCertificate : fixture.encryptCertificate;
            final X509Certificate replacement = pkiUtil.createCertificateWithSubject(
                    BigInteger.valueOf(1756906), "CN=peer-replacement,O=eDelivery,C=EU");
            assertNotEquals(original, replacement);
            final KeystorePersistenceInfo truststoreInfo = keystorePersistenceService.getTrustStorePersistenceInfo();
            final DomainCryptoServiceImpl nodeA = applicationContext.getBean(DomainCryptoServiceFactory.class).domainCryptoService(DOMAIN);
            assertNotSame(nodeA.getTrustStore(), multiDomainCertificateProvider.getTrustStore(DOMAIN),
                    "The peer and saving node must have independent in-memory truststores");
            assertEquals(original, nodeA.getTrustStore().getCertificate(replacedAlias));

            final Message delayedReload = replacePeerCertificateWithoutDeliveringReload(nodeA, replacement, replacedAlias);
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(), "Peer replacement must commit before Save starts");
            assertEquals(replacement, nodeA.getTrustStore().getCertificate(replacedAlias));
            assertEquals(replacement, readPersistedPartyRemovalTruststore(truststoreInfo).getCertificate(replacedAlias));
            assertEquals(original, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, replacedAlias),
                    "Node B must still hold the old certificate before processing the delayed reload");

            // Only remove the dynamic receiver: no uploads or static-party removals may refresh B before cleanup.
            partyService.updateParties(parties, new HashMap<>());
            final KeyStore persistedAfterSave = readPersistedPartyRemovalTruststore(truststoreInfo);
            final ReloadTruststoreCommandTask reload = applicationContext.getBean(ReloadTruststoreCommandTask.class);
            assertTrue(reload.canHandle(delayedReload.getStringProperty(Command.COMMAND)));
            reload.execute(Map.of(MessageConstants.DOMAIN, delayedReload.getStringProperty(MessageConstants.DOMAIN)));
            final X509Certificate certificateAfterReload = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, replacedAlias);
            LOG.info("Delayed peer truststore reload; profiles [{}], purpose [{}], replacement retained on disk [{}], retained on B [{}]",
                    profilesActive, replacedPurpose, replacement.equals(persistedAfterSave.getCertificate(replacedAlias)),
                    replacement.equals(certificateAfterReload));
            assertAll("Parties Save on a stale peer must preserve the already committed replacement",
                    () -> assertEquals(replacement, persistedAfterSave.getCertificate(replacedAlias), "Save must retain A's replacement in the shared truststore"),
                    () -> assertEquals(replacement, certificateAfterReload, "Delayed reload must retain A's replacement on B"),
                    () -> assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName)),
                    () -> assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName)));
        }
    }

    /**
     * Uses the existing transactional crypto writer and real broker, returning the notification without invoking
     * B's reload handler. The caller delivers it after Parties Save, so publication and cache application differ.
     */
    private Message replacePeerCertificateWithoutDeliveringReload(DomainCryptoServiceImpl peer,
                                                                  X509Certificate replacement, String alias) throws Exception {
        try (Connection connection = clusterJmsSender.getConnectionFactory().createConnection();
             Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
             MessageConsumer consumer = session.createConsumer(clusterCommandTopic,
                     Command.COMMAND + " = '" + Command.RELOAD_TRUSTSTORE + "'")) {
            connection.start();
            final Boolean changed = new TransactionTemplate(partyRemovalTransactionManager)
                    .execute(status -> peer.addCertificateToTrustStore(replacement, alias, true));
            assertEquals(Boolean.TRUE, changed, "Node A must persist the replacement through the real crypto writer");
            final Message notification = consumer.receive(5000);
            assertNotNull(notification, "The committed peer replacement must publish RELOAD_TRUSTSTORE");
            assertEquals(DOMAIN.getCode(), notification.getStringProperty(MessageConstants.DOMAIN));
            return notification;
        }
    }

    /** Reads the physical domain truststore without reloading or changing the crypto service's cached copy. */
    private KeyStore readPersistedPartyRemovalTruststore(KeystorePersistenceInfo truststoreInfo) throws Exception {
        final KeyStore persistedStore = KeyStore.getInstance(truststoreInfo.getType());
        try (InputStream content = new ByteArrayInputStream(keystorePersistenceService.loadStore(truststoreInfo).getContent())) {
            persistedStore.load(content, truststoreInfo.getPassword().toCharArray());
        }
        return persistedStore;
    }

    /**
     * Pauses at existing fingerprint/cleanup log boundaries. Observes real Java-monitor or H2 row-lock contention,
     * so a timeout is never accepted as proof of serialization. Each upload owns an independent domain transaction.
     */
    private class VerifiedCertificateRemovalProbe implements AutoCloseable {
        private final CountDownLatch checkReached = new CountDownLatch(1);
        private final CountDownLatch resumeDeletion = new CountDownLatch(1);
        private final AtomicInteger observations = new AtomicInteger();
        private final Logger logger = (Logger) LoggerFactory.getLogger(DynamicDiscoveryCertificateCleanupService.class);
        private final Level originalLevel = logger.getLevel();
        private final AppenderBase<ILoggingEvent> appender;
        private final JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        private final AtomicReference<Thread> uploadingThread = new AtomicReference<>();
        private final AtomicReference<Integer> uploadSession = new AtomicReference<>();
        private final boolean clustered;
        private final boolean originalClustered;
        private Thread savingThread;
        private Integer saveSession;

        private VerifiedCertificateRemovalProbe(String replacedAlias, boolean clustered, boolean afterFinalCheck) {
            this.clustered = clustered;
            originalClustered = domibusPropertyProvider.getBooleanProperty(DOMAIN, DOMIBUS_DEPLOYMENT_CLUSTERED);
            setClusteredProperty(clustered);
            appender = new AppenderBase<>() {
                @Override
                protected void append(ILoggingEvent event) {
                    final boolean finalCheck = "Deleting discovery certificate aliases [{}] for manually removed dynamic parties".equals(event.getMessage())
                            && event.getFormattedMessage().contains(replacedAlias);
                    final boolean initialCheck = event.getMessage().startsWith("SIGN certificate alias")
                            && event.getMessage().contains("matches a recorded discovery fingerprint");
                    if (Thread.currentThread() == savingThread && (afterFinalCheck ? finalCheck : initialCheck)
                            && observations.compareAndSet(0, 1)) {
                        pauseBeforeDeletion();
                    }
                }
            };
            appender.start();
            logger.setLevel(Level.DEBUG);
            logger.addAppender(appender);
        }

        private void pauseBeforeDeletion() {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            saveSession = jdbcTemplate.queryForObject("SELECT SESSION_ID()", Integer.class);
            checkReached.countDown();
            try {
                assertTrue(resumeDeletion.await(30, TimeUnit.SECONDS), "The test must resume certificate deletion");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the concurrent certificate replacement", exception);
            }
        }

        private CompletableFuture<Boolean> replaceCertificate(X509Certificate replacement, String alias) {
            return submitConcurrentPartyOperation(() -> new TransactionTemplate(partyRemovalTransactionManager).execute(status -> {
                uploadingThread.set(Thread.currentThread());
                uploadSession.set(jdbcTemplate.queryForObject("SELECT SESSION_ID()", Integer.class));
                return multiDomainCertificateProvider.addCertificateToTrustStore(DOMAIN, replacement, alias, true);
            }));
        }

        /** Allows the original unprotected interleaving, or verifies the writer really waits on cleanup's lock. */
        private void awaitUploadCompletedOrBlocked(CompletableFuture<Boolean> upload) {
            await().atMost(10, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                    .until(() -> upload.isDone() || isUploadBlockedByCleanup());
            LOG.info("Concurrent certificate upload; clustered [{}], completed before cleanup resumed [{}]", clustered, upload.isDone());
        }

        private boolean isUploadBlockedByCleanup() {
            if (uploadSession.get() == null) {
                return false;
            }
            if (clustered) {
                // Test-only H2 diagnostics identify this upload's session and the saving transaction that blocks it.
                return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.SESSIONS "
                                + "WHERE SESSION_ID = ? AND BLOCKER_ID = ? AND UPPER(EXECUTING_STATEMENT) LIKE '%TB_LOCK%'",
                        Integer.class, uploadSession.get(), saveSession) == 1;
            }
            final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(uploadingThread.get().getId(), 30);
            return info != null && info.getThreadState() == Thread.State.BLOCKED
                    && info.getLockOwnerId() == savingThread.getId()
                    && Arrays.stream(info.getStackTrace()).anyMatch(frame ->
                    frame.getClassName().equals("eu.domibus.core.multitenancy.lock.SynchronizationService"));
        }

        private List<ValidationIssue> saveParties(List<eu.domibus.api.party.Party> parties) {
            savingThread = Thread.currentThread();
            return partyService.updateParties(parties, new HashMap<>());
        }

        @Override
        public void close() {
            resumeDeletion.countDown();
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
            appender.stop();
            setClusteredProperty(originalClustered);
        }
    }

    /**
     * Reads sending processes while invalidation or a normal PMode refresh clears their cached references.
     * Real discovery supplies the processes and distinct SIGN/ENCRYPT certificates; the probe only controls
     * the interleaving after the reader has observed a nonempty collection and before it selects that collection.
     */
    @ParameterizedTest
    @CsvSource({"false,false,false", "false,false,true", "false,true,false", "false,true,true",
            "true,false,false", "true,false,true", "true,true,false", "true,true,true"})
    public void dynamicProcessReadSurvivesConcurrentCacheClear(boolean profilesActive, boolean filtered,
                                                               boolean refresh) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:concurrent-process-cache", profilesActive)) {
            fixture.discoverReceiver();
            final DynamicDiscoveryPModeProvider provider =
                    (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            final List<String> expectedNames = readSendingProcesses(provider, filtered).stream()
                    .map(Process::getName).sorted().collect(Collectors.toList());
            assertFalse(expectedNames.isEmpty(), "The real sending PMode must supply dynamic processes");
            try (DynamicProcessCacheProbe probe = new DynamicProcessCacheProbe(provider)) {
                final CompletableFuture<Collection<Process>> read = submitConcurrentPartyOperation(() -> {
                    probe.readerThread = Thread.currentThread();
                    return readSendingProcesses(provider, filtered);
                });
                CompletableFuture<Void> clear = null;
                try {
                    assertTrue(probe.nonemptyCheckReached.await(30, TimeUnit.SECONDS), "The reader must observe the populated cache");
                    clear = submitConcurrentPartyOperation(() -> {
                        probe.writerThread.set(Thread.currentThread());
                        if (refresh) {
                            provider.refresh();
                        } else {
                            provider.invalidateConfiguration();
                        }
                        return null;
                    });
                    probe.awaitClearOrLockContention(clear);
                    LOG.info("Concurrent dynamic-process read; profiles [{}], filtered [{}], refresh [{}], responder cache null [{}]",
                            profilesActive, filtered, refresh, probe.target.dynamicResponderProcesses == null);
                    probe.resumeRead.countDown();
                    final Collection<Process> processes = assertDoesNotThrow(() -> read.get(30, TimeUnit.SECONDS),
                            "Concurrent cache clearing must not fail dynamic-process selection");
                    assertNotNull(processes, "Concurrent cache clearing must not return null dynamic processes");
                    assertEquals(expectedNames, processes.stream().map(Process::getName).sorted().collect(Collectors.toList()));
                } finally {
                    probe.resumeRead.countDown();
                    probe.resumeReload.countDown();
                    if (clear != null) {
                        clear.get(30, TimeUnit.SECONDS);
                    }
                    // Join even a failed reader before restoring shared PMode state; the assertion above reports its cause.
                    read.handle((result, failure) -> null).get(30, TimeUnit.SECONDS);
                }
            }
            assertTrue(isPartyPresentInTheResponderParties(fixture.partyName));
            assertNotNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
        }
    }

    /** Exercises both public process-selection methods used by dynamic-discovery consumers. */
    private Collection<Process> readSendingProcesses(DynamicDiscoveryPModeProvider provider, boolean filtered) {
        return filtered ? provider.getDynamicProcesses(ProcessingType.PUSH, MSHRole.SENDING)
                : provider.getDynamicProcesses(MSHRole.SENDING);
    }

    /**
     * Preserves the real process objects and isEmpty result, pausing only the first reader's completed check.
     * Normal refresh is paused at its existing load log, after clearing caches and before rebuilding them.
     * Monitor ownership is observed directly so the same test can validate a reader protected by the PMode lock.
     */
    private class DynamicProcessCacheProbe implements AutoCloseable {
        private final CountDownLatch nonemptyCheckReached = new CountDownLatch(1);
        private final CountDownLatch resumeRead = new CountDownLatch(1);
        private final CountDownLatch reloadReached = new CountDownLatch(1);
        private final CountDownLatch resumeReload = new CountDownLatch(1);
        private final AtomicReference<Thread> writerThread = new AtomicReference<>();
        private final Object configurationLock = ConfigurationLockContainer.getForDomain(DOMAIN);
        private final DynamicDiscoveryPModeProvider provider;
        private final DynamicDiscoveryPModeProvider target;
        private final Logger logger = (Logger) LoggerFactory.getLogger(DynamicDiscoveryPModeProvider.class);
        private final Level originalLevel = logger.getLevel();
        private final AppenderBase<ILoggingEvent> appender;
        private Thread readerThread;

        private DynamicProcessCacheProbe(DynamicDiscoveryPModeProvider provider) {
            this.provider = provider;
            target = AopTestUtils.getUltimateTargetObject(provider);
            final Collection<Process> originalProcesses = target.dynamicResponderProcesses;
            assertNotNull(originalProcesses);
            assertFalse(originalProcesses.isEmpty());
            target.dynamicResponderProcesses = new ArrayList<>(originalProcesses) {
                @Override
                public boolean isEmpty() {
                    final boolean empty = super.isEmpty();
                    if (Thread.currentThread() == readerThread && nonemptyCheckReached.getCount() > 0) {
                        nonemptyCheckReached.countDown();
                        awaitResume(resumeRead, "dynamic-process reader");
                    }
                    return empty;
                }
            };
            appender = new AppenderBase<>() {
                @Override
                protected void append(ILoggingEvent event) {
                    if (Thread.currentThread() == writerThread.get()
                            && "Initialising the dynamic discovery configuration.".equals(event.getMessage())) {
                        reloadReached.countDown();
                        awaitResume(resumeReload, "PMode reload");
                    }
                }
            };
            appender.start();
            logger.setLevel(Level.DEBUG);
            logger.addAppender(appender);
        }

        private void awaitResume(CountDownLatch latch, String operation) {
            try {
                assertTrue(latch.await(30, TimeUnit.SECONDS), "The test must resume " + operation);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting to resume " + operation, exception);
            }
        }

        /** Accepts an actual clear/load boundary or verifies the writer waits on the reader's domain monitor. */
        private void awaitClearOrLockContention(CompletableFuture<Void> clear) {
            await().atMost(10, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                    .until(() -> clear.isDone() || reloadReached.getCount() == 0 || isWriterBlockedByReader());
            if (clear.isDone()) {
                clear.join();
            }
        }

        private boolean isWriterBlockedByReader() {
            final Thread writer = writerThread.get();
            if (writer == null) {
                return false;
            }
            final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(writer.getId());
            return info != null && info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null
                    && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(configurationLock)
                    && info.getLockOwnerId() == readerThread.getId();
        }

        @Override
        public void close() {
            resumeRead.countDown();
            resumeReload.countDown();
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
            appender.stop();
            provider.refresh();
        }
    }

    /**
     * Keeps discovery's flushed party update in an outer transaction, then starts Parties Save on another worker.
     * The probe verifies the real database row wait before allowing discovery to select process candidates again.
     * Both commands must finish successfully, including when the receiver has distinct SIGN/ENCRYPT certificates.
     */
    @ParameterizedTest
    @CsvSource({"false", "true"})
    public void discoveryWithOuterTransactionDoesNotDeadlockPartyRemoval(boolean profilesActive) throws Exception {
        try (ManualPartyRemovalFixture fixture = new ManualPartyRemovalFixture("0208:discovery-save-lock-order", profilesActive)) {
            fixture.discoverReceiver();
            fixture.assertDiscoveryMetadataPresent(1);
            final List<eu.domibus.api.party.Party> parties = fixture.retainedParties();
            final DynamicDiscoveryPModeProvider provider =
                    (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
            final UserMessage message = buildUserMessage(fixture.finalRecipient);
            message.setMessageId(UUID.randomUUID() + "@domibus.eu");
            try (DiscoveryPartyRowLockProbe probe = new DiscoveryPartyRowLockProbe(fixture.partyName)) {
                final CompletableFuture<Void> discovery = submitConcurrentPartyOperation(() ->
                        new TransactionTemplate(partyRemovalTransactionManager).execute(status -> {
                            probe.discoveryThread = Thread.currentThread();
                            probe.discoverySession = probe.jdbc.queryForObject("SELECT SESSION_ID()", Integer.class);
                            try {
                                provider.lookupAndUpdateConfigurationForToPartyId(fixture.lookupCacheKey, message,
                                        DynamicDiscoveryValueSource.FINAL_RECIPIENT);
                            } catch (EbMS3Exception exception) {
                                throw new IllegalStateException("Discovery failed inside its outer transaction", exception);
                            }
                            return null;
                        }));
                CompletableFuture<List<ValidationIssue>> save = null;
                try {
                    assertTrue(probe.partyFlushed.await(30, TimeUnit.SECONDS), "Discovery must flush its receiver and release the PMode monitor");
                    save = submitConcurrentPartyOperation(() ->
                            new TransactionTemplate(partyRemovalTransactionManager).execute(status -> {
                                probe.savingThread.set(Thread.currentThread());
                                probe.saveSession.set(probe.jdbc.queryForObject("SELECT SESSION_ID()", Integer.class));
                                // Bound the deliberately reproduced DB wait, allowing time to inspect both lock owners.
                                probe.jdbc.execute("SET LOCK_TIMEOUT 10000");
                                try {
                                    return partyService.updateParties(parties, new HashMap<>());
                                } finally {
                                    probe.jdbc.execute("SET LOCK_TIMEOUT 3000");
                                }
                            }));
                    probe.awaitSaveWaitingOnDiscovery();
                    probe.resumeDiscovery.countDown();
                    await().atMost(5, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS)
                            .until(() -> discovery.isDone() || probe.discoveryWaitsOnSave());
                    LOG.info("Discovery/Parties Save lock order; profiles [{}], discovery waits on save monitor [{}], save waits on discovery row [{}]",
                            profilesActive, probe.discoveryWaitsOnSave(), probe.saveWaitsOnDiscoveryRow());
                } finally {
                    probe.resumeDiscovery.countDown();
                    // Join both real transactions before restoring the shared PMode, even if either command fails.
                    if (save != null) {
                        save.handle((result, failure) -> {
                            if (failure != null) {
                                LOG.info("Parties Save failed during the discovery row-lock overlap", failure);
                            }
                            return null;
                        }).get(30, TimeUnit.SECONDS);
                    }
                    discovery.handle((result, failure) -> {
                        if (failure != null) {
                            LOG.info("Discovery failed during the Parties Save lock overlap", failure);
                        }
                        return null;
                    }).get(30, TimeUnit.SECONDS);
                }
                assertNotNull(save);
                final CompletableFuture<List<ValidationIssue>> completedSave = save;
                assertAll("Discovery and Parties Save must complete without a row-lock timeout",
                        () -> assertDoesNotThrow(() -> discovery.get(1, TimeUnit.SECONDS)),
                        () -> assertDoesNotThrow(() -> completedSave.get(1, TimeUnit.SECONDS)));
                assertEquals(0, probe.countOrphanedPartyChildRows(),
                        "Deleting the party while discovery replaces its identifiers must not leave identifiers or process associations without a party");
            }
            fixture.assertDiscoveryMetadataRemoved();
            assertNull(dynamicPartyDao.findDynamicParty(fixture.partyName));
            assertNull(multiDomainPModeProvider.getPartyByName(fixture.partyName));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
            assertNull(multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
        }
    }

    /** Controls only the interleaving; persistence, row locks and domain-monitor ownership remain real. */
    private class DiscoveryPartyRowLockProbe implements AutoCloseable {
        private final CountDownLatch partyFlushed = new CountDownLatch(1);
        private final CountDownLatch resumeDiscovery = new CountDownLatch(1);
        private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        private final AtomicReference<Thread> savingThread = new AtomicReference<>();
        private final AtomicReference<Integer> saveSession = new AtomicReference<>();
        private final Object configurationLock = ConfigurationLockContainer.getForDomain(DOMAIN);
        private final Logger logger = (Logger) LoggerFactory.getLogger(DynamicDiscoveryPModeProvider.class);
        private final Level originalLevel = logger.getLevel();
        private final AppenderBase<ILoggingEvent> appender;
        private Thread discoveryThread;
        private Integer discoverySession;

        private final String partyName;

        private DiscoveryPartyRowLockProbe(String partyName) {
            this.partyName = partyName;
            appender = new AppenderBase<>() {
                @Override
                protected void append(ILoggingEvent event) {
                    if (Thread.currentThread() == discoveryThread
                            && event.getMessage().startsWith("Using resolved PMode receiver name")
                            && event.getFormattedMessage().contains(partyName)) {
                        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                        assertFalse(Thread.holdsLock(configurationLock), "Registration has released its Java lock while the outer transaction retains DB locks");
                        partyFlushed.countDown();
                        try {
                            assertTrue(resumeDiscovery.await(30, TimeUnit.SECONDS), "The test must resume discovery");
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError("Interrupted while discovery retains its party row lock", exception);
                        }
                    }
                }
            };
            appender.start();
            logger.setLevel(Level.DEBUG);
            logger.addAppender(appender);
        }

        /**
         * Counts committed party child rows (identifiers and process associations) without a parent party;
         * a concurrent deletion must not leave any. Runs in a transaction so the connection uses the domain schema.
         */
        private int countOrphanedPartyChildRows() {
            return new TransactionTemplate(partyRemovalTransactionManager).execute(status ->
                    jdbc.queryForObject("SELECT COUNT(*) FROM TB_PM_PARTY_IDENTIFIER i "
                            + "LEFT JOIN TB_PM_PARTY p ON p.ID_PK = i.FK_PARTY WHERE p.ID_PK IS NULL", Integer.class)
                    + jdbc.queryForObject("SELECT COUNT(*) FROM TB_PM_JOIN_PROCESS_INIT_PARTY j "
                            + "LEFT JOIN TB_PM_PARTY p ON p.ID_PK = j.PARTY_FK WHERE p.ID_PK IS NULL", Integer.class)
                    + jdbc.queryForObject("SELECT COUNT(*) FROM TB_PM_JOIN_PROCESS_RESP_PARTY j "
                            + "LEFT JOIN TB_PM_PARTY p ON p.ID_PK = j.PARTY_FK WHERE p.ID_PK IS NULL", Integer.class));
        }

        private void awaitSaveWaitingOnDiscovery() {
            await().atMost(5, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS).until(this::saveWaitsOnDiscoveryRow);
        }

        private boolean saveWaitsOnDiscoveryRow() {
            if (saveSession.get() == null) {
                return false;
            }
            return jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.SESSIONS "
                            + "WHERE SESSION_ID = ? AND BLOCKER_ID = ? AND UPPER(EXECUTING_STATEMENT) LIKE '%TB_PM_PARTY%'",
                    Integer.class, saveSession.get(), discoverySession) == 1;
        }

        private boolean discoveryWaitsOnSave() {
            final Thread saver = savingThread.get();
            final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(discoveryThread.getId());
            return saver != null && info != null && info.getThreadState() == Thread.State.BLOCKED
                    && info.getLockInfo() != null
                    && info.getLockInfo().getIdentityHashCode() == System.identityHashCode(configurationLock)
                    && info.getLockOwnerId() == saver.getId();
        }

        @Override
        public void close() {
            resumeDiscovery.countDown();
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
            appender.stop();
        }
    }

    private record ConcurrentDiscoveryOutcome(MessageExchangeConfiguration exchange, Exception failure) { }

    /** Resolves through the real sending path and preserves a concurrent rejection for state verification. */
    private ConcurrentDiscoveryOutcome resolveConcurrentMessage(UserMessage message) {
        try {
            return new ConcurrentDiscoveryOutcome(multiDomainPModeProvider.findUserMessageExchangeContext(
                    message, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT), null);
        } catch (Exception exception) {
            LOG.info("Concurrent discovery rejected while Parties Save commits; checking resulting receiver state", exception);
            return new ConcurrentDiscoveryOutcome(null, exception);
        }
    }

    /** Checks the cached consumer before a PMode getter can hide an inconsistent receiver by reloading it. */
    private void assertConcurrentDiscoveryState(ManualPartyRemovalFixture fixture, ConcurrentDiscoveryOutcome outcome,
                                                boolean profilesActive, boolean evictCache) throws Exception {
        final boolean cachedPartyPresent = isPartyPresentInTheResponderParties(fixture.partyName);
        final boolean persistedPartyPresent = dynamicPartyDao.findDynamicParty(fixture.partyName) != null;
        LOG.info("Concurrent discovery/removal; profiles [{}], evicted [{}], discovery succeeded [{}], cached receiver [{}], persisted receiver [{}]",
                profilesActive, evictCache, outcome.failure() == null, cachedPartyPresent, persistedPartyPresent);
        assertEquals(persistedPartyPresent, cachedPartyPresent, "Process cache must agree with the committed dynamic receiver");
        assertNull(outcome.failure(), "Discovery must succeed after waiting for Parties Save to commit");
        assertNotNull(outcome.exchange());
        assertEquals(fixture.partyName, outcome.exchange().getReceiverParty());
        assertTrue(persistedPartyPresent, "Successful discovery must persist its receiver");
        fixture.assertDiscoveryMetadataPresent(2);
        assertEquals(fixture.signCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.signAlias));
        assertEquals(fixture.encryptCertificate, multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, fixture.encryptAlias));
    }

    /** Runs an independent command through the existing executor's domain and authentication propagation. */
    private <T> CompletableFuture<T> submitConcurrentPartyOperation(Callable<T> operation) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return CompletableFuture.supplyAsync(() -> domainTaskExecutor.submitCallable(
                operation, DOMAIN, authentication, ExecutorWaitPolicy.WAIT, 30L, TimeUnit.SECONDS, null));
    }

    /** Pauses the real truststore write and observes competing workers waiting on the domain's PMode monitor. */
    private class ConcurrentPartyRemovalProbe implements AutoCloseable {
        private final CountDownLatch firstWriteReached = new CountDownLatch(1);
        private final CountDownLatch releaseFirstWrite = new CountDownLatch(1);
        private final AtomicReference<Thread> competingThread = new AtomicReference<>();
        private final Object configurationLock = ConfigurationLockContainer.getForDomain(DOMAIN);
        private final IOException writeFailure = new IOException("EDELIVERY-17569: concurrent first-save truststore failure");
        private final DomibusConfigurationManagerSpi configurationProvider;
        private Thread savingThread;

        private ConcurrentPartyRemovalProbe(String truststoreLocation) {
            this(truststoreLocation, true);
        }

        private ConcurrentPartyRemovalProbe(String truststoreLocation, boolean failWrite) {
            configurationProvider = Mockito.spy(DomibusConfigurationManagerSpiProvider.getConfigurationProvider());
            Mockito.doAnswer(invocation -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                assertTrue(Thread.holdsLock(configurationLock), "The save must hold the PMode lock while its transaction is open");
                savingThread = Thread.currentThread();
                firstWriteReached.countDown();
                assertTrue(releaseFirstWrite.await(30, TimeUnit.SECONDS), "The test must release the first write");
                if (failWrite) {
                    throw new DomibusConfigurationManagerSpiException("Could not write truststore", writeFailure);
                }
                return invocation.callRealMethod();
            }).when(configurationProvider).storeResource(Mockito.argThat(resource -> truststoreLocation.equals(resource.getLocation())));
        }

        /** Captures the real domain executor worker, without changing the command's transaction or locks. */
        private <T> CompletableFuture<T> submitCompetingOperation(Callable<T> operation) {
            return submitConcurrentPartyOperation(() -> {
                competingThread.set(Thread.currentThread());
                return operation.call();
            });
        }

        /** Observes monitor ownership directly; elapsed time alone is not evidence that the command was serialized. */
        private void awaitCompetingOperationBlocked() {
            await().atMost(10, TimeUnit.SECONDS).pollInterval(10, TimeUnit.MILLISECONDS).untilAsserted(() -> {
                final Thread worker = competingThread.get();
                assertNotNull(worker, "The competing domain executor worker must start");
                final ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(worker.getId());
                assertNotNull(info);
                assertEquals(Thread.State.BLOCKED, info.getThreadState());
                assertNotNull(info.getLockInfo());
                assertEquals(System.identityHashCode(configurationLock), info.getLockInfo().getIdentityHashCode());
                assertEquals(savingThread.getId(), info.getLockOwnerId(), "The competing worker must wait for the actual saving thread");
            });
        }

        private RuntimeException failFirstSave(List<eu.domibus.api.party.Party> parties) {
            final RuntimeException error = assertThrows(RuntimeException.class, () -> saveFirst(parties));
            LOG.info("Expected first concurrent party-save failure before truststore write", error);
            return error;
        }

        private List<ValidationIssue> saveFirst(List<eu.domibus.api.party.Party> parties) {
            // Mockito's static scope belongs to this worker; the probe controls only its physical truststore write.
            try (MockedStatic<DomibusConfigurationManagerSpiProvider> provider = Mockito.mockStatic(
                    DomibusConfigurationManagerSpiProvider.class, Mockito.CALLS_REAL_METHODS)) {
                provider.when(DomibusConfigurationManagerSpiProvider::getConfigurationProvider).thenReturn(configurationProvider);
                return partyService.updateParties(parties, new HashMap<>());
            }
        }

        @Override
        public void close() {
            releaseFirstWrite.countDown();
        }
    }

    @Test
    public void testRemoveDynamicParty() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

//        final InputStream inputStream = new ClassPathResource(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION).getInputStream();
//        pModeService.updatePModeFile(IOUtils.toByteArray(inputStream), "PModeTemplate.xml");

        //clean up
        cleanBeforeLookup();

        //check dynamic party is added in db
        DynamicParty dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNull(dynamicParty1);

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        List<DynamicParty> all = dynamicPartyDao.findAll();
        Assertions.assertEquals(2, all.size());

        //check dynamic party is added in db
        dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNotNull(dynamicParty1);

        //remove the dynamic party and update the parties
        List<eu.domibus.api.party.Party> parties = partyService.getParties(null, null, null, null, null, 0, 1000);
        parties.removeIf(party -> party.getName().equals(expectedDynamicPartyName(PARTY_NAME1)));
        partyService.updateParties(parties, new HashMap<>());

        //verify that the dynamic party is removed from the db
        dynamicParty1 = dynamicPartyDao.findDynamicParty(expectedDynamicPartyName(PARTY_NAME1));
        assertNull(dynamicParty1);

        refreshPmode();
        //double check
        DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        Boolean exists = dynamicDiscoveryPModeProvider.getConfiguration().getBusinessProcesses().getParties().stream()
                .anyMatch(party -> party.getName().equals(expectedDynamicPartyName(PARTY_NAME1)));
        assertFalse(exists);
    }

    @Test
    public void deleteDynamicPartiesNotDiscoveredInTheLastPeriod() throws
            EbMS3Exception, KeyStoreException, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);

        //clean up
        cleanBeforeLookup();

        //we check the number of parties in the Pmode before running the test
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(1);

        final String finalRecipient1 = FINAL_RECIPIENT1;//party1
        final String finalRecipient2 = FINAL_RECIPIENT2;//party1
        final String finalRecipient3 = FINAL_RECIPIENT3;//party2
        //we skip finalRecipient4 because it's configured with party3 which has an expired certificate
        final String finalRecipient5 = FINAL_RECIPIENT5;//party4
        String partyName1 = expectedDynamicPartyName(PARTY_NAME1);
        String partyName2 = expectedDynamicPartyName(PARTY_NAME2);
        String partyName4 = expectedDynamicPartyName(PARTY_NAME4);

        //---finalRecipient1, party1, certificate1

        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient1, PARTY_NAME1, 3, 2, 1, 1);

        //we set the DDC time for the finalRecipient1 to 25h ago
        Date ddcTimeFinalRecipient1 = DateUtils.addHours(new Date(), 25 * -1);
        setDynamicDiscoveryTime(finalRecipient1, ddcTimeFinalRecipient1);

        //---finalRecipient2, party1, certificate1
        //we expect the party and the certificate are not added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient2, PARTY_NAME1, 3, 2, 1, 2);
        //we set the DDC time for the finalRecipient2 to 2h ago
        Date ddcTimeFinalRecipient2 = DateUtils.addHours(new Date(), 2 * -1);
        setDynamicDiscoveryTime(finalRecipient2, ddcTimeFinalRecipient2);

        //finalRecipient3, party2, certificate2
        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient3, PARTY_NAME2, 4, 3, 2, 3);
        //we set the DDC time for the finalRecipient3 to 4h ago
        Date ddcTimeFinalRecipient3 = DateUtils.addHours(new Date(), 4 * -1);
        setDynamicDiscoveryTime(finalRecipient3, ddcTimeFinalRecipient3);

        //finalRecipient5, party4, certificate4
        //we expect the party and the certificate are added in the PMode and truststore
        doLookupForFinalRecipient(finalRecipient5, PARTY_NAME4, 5, 4, 3, 4);
        //we keep the final recipient5 discovery time to the current time

        //we expect 5 entries in the truststore and 4 entries the Pmode
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(4);
        dynamicDiscoveryAssertionUtil.verifyNumberOfEntriesInTheTruststore(5);

        //we verify that de party2 is persisted
        DynamicParty dynamicParty2 = dynamicPartyDao.findDynamicParty(partyName2);
        assertNotNull(dynamicParty2);

        //we set the retention to 3h and start clean up
        dynamicDiscoveryLookupService.deleteDDCLookupEntriesNotDiscoveredInTheLastPeriod(3, () -> false);

        //we verify that de party2 was deleted from the db
        dynamicParty2 = dynamicPartyDao.findDynamicParty(partyName2);
        assertNull(dynamicParty2);

        //we expect 4 entries in the truststore and 3 entries the Pmode: party 2 was deleted from the Pmode and certificate 2 deleted from the truststore
        dynamicDiscoveryAssertionUtil.verifyListOfPartiesFromPmodeSize(3);

        List<DynamicParty> all = dynamicPartyDao.findAll();
        Assertions.assertEquals(3, all.size());
        Assertions.assertTrue(all.stream().anyMatch(party -> party.getName().equals(partyName1)));
        Assertions.assertTrue(all.stream().anyMatch(party -> party.getName().equals(partyName4)));
    }

    @Test
    public void propagateAddingPartyOnAnotherNode() throws
            EbMS3Exception, KeyStoreException, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();

        String partyName = "anotherParty";

        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        final eu.domibus.common.model.configuration.Configuration configuration = dynamicDiscoveryPModeProvider.getConfiguration();
        Party party = configuration.getParty();

        //add a dynamic party directly into db, like it was added on another node
        createDynamicPartyInDb(partyName, configuration, party);

        assertTrue(dynamicPartyDao.findAll().stream().anyMatch(p -> p.getName().equals(partyName)));

        //simulate the propagation of party addition to another node
        partyService.addDynamicParty(partyName);

        //check it is successfully added in the PMode
        assertTrue(configuration.getBusinessProcesses().getParties().stream().anyMatch(p -> p.getName().equals(partyName)));
    }

    private void createDynamicPartyInDb(String partyName, Configuration configuration, Party party) {
        DynamicParty dynamicParty = new DynamicParty();
        dynamicParty.setEndpoint("http://localhost:8080/anotherParty");
        dynamicParty.setName(partyName);
        dynamicParty.setUserName("anotherPartyUserName");
        dynamicParty.setPassword("anotherPartyUserPassword");
        dynamicParty.setDynamic(true);
        dynamicParty.setBusinessProcess(configuration.getBusinessProcesses().getEntityId());

        final Identifier referenceIdentifier = party.getIdentifiers().getFirst();
        final DynamicIdentifier dynamicIdentifier = new DynamicIdentifier();
        dynamicIdentifier.setPartyId(partyName);
        dynamicIdentifier.setPartyIdType(referenceIdentifier.getPartyIdType().getEntityId());
        dynamicIdentifier.setPartyIdTypeValue(referenceIdentifier.getPartyIdType().getValue());
        dynamicParty.getIdentifiers().add(dynamicIdentifier);

        for (Process process : configuration.getBusinessProcesses().getProcesses()) {
            dynamicPartyDao.addInitiatorParties(party, dynamicParty, process);
            dynamicPartyDao.addResponderParties(party, dynamicParty, process);
        }

        dynamicPartyDao.update(dynamicParty);
        dynamicPartyDao.flush();
    }

    @Test
    public void testPropagateRemoveDynamicParty() throws EbMS3Exception, XmlProcessingException, IOException {
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();

        final UserMessage userMessage = buildUserMessage(FINAL_RECIPIENT1);
        //it triggers dynamic discovery lookup in SMP  because toParty is empty
        //id adds in the PMode the discovered party and it adds in the truststore the certificate of the discovered party
        assertNotNull(multiDomainPModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.FINAL_RECIPIENT));

        String partyName = expectedDynamicPartyName(PARTY_NAME1);
        List<DynamicParty> all = dynamicPartyDao.findAll();
        Assertions.assertEquals(2, all.size());
        //check dynamic party is added in db
        DynamicParty dynamicParty1 = dynamicPartyDao.findDynamicParty(partyName);
        assertNotNull(dynamicParty1);

        //remove the dynamic party from db
        dynamicPartyDao.deleteByName(partyName);

        //verify that the dynamic party is removed from the db
        dynamicParty1 = dynamicPartyDao.findDynamicParty(partyName);
        assertNull(dynamicParty1);

        //simulate the propagation of party deletion to another node
        pModeProvider.removeParties(Arrays.asList(partyName));

        final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        final eu.domibus.common.model.configuration.Configuration configuration = dynamicDiscoveryPModeProvider.getConfiguration();
        //check it is successfully added in the PMode
        assertTrue(configuration.getBusinessProcesses().getParties().stream().noneMatch(p -> p.getName().equals(partyName)));
    }

    /**
     * Test that tries to add a certificate in the truststore when another certificate with the same SKI exists.
     * The test should fail with a DomibusCertificateException.
     */
    @Test
    public void testAddCertificateWithSameSKI() throws Exception {
        // Initialize the Dynamic Discovery environment
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();

        KeyPair keyPair = PKIUtil.generateKeyPair();
        // generate 2 certificates from the same keypair => same SKI
        Date notBefore = DateUtils.addDays(Calendar.getInstance().getTime(), -30);
        Date notAfter = DateUtils.addDays(Calendar.getInstance().getTime(), 30);
        final X509Certificate cert1 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1),
                "CN=cert1,OU=Domibus,O=eDelivery,C=EU", notBefore, notAfter, keyPair);
        final X509Certificate cert2 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(2),
                "CN=cert2,OU=Domibus,O=eDelivery,C=EU", notBefore, notAfter, keyPair);


        // Configure the system to return cert2 when doLookupForFinalRecipient is called with testRecipient2
        String finalRecipient1 = "testRecipient1";
        DynamicDiscoveryServicePEPPOLConfigurationMockup.addParticipantConfiguration(finalRecipient1, "cert1",
                "peppol-transport-as4-v2_0", new SMPProcessIdentifier("bdx:noprocess", "tc1"), cert1);

        String finalRecipient2 = "testRecipient2";
        DynamicDiscoveryServicePEPPOLConfigurationMockup.addParticipantConfiguration(finalRecipient2, "cert2",
                "peppol-transport-as4-v2_0", new SMPProcessIdentifier("bdx:noprocess", "tc1"), cert2);

        // Call doLookupForFinalRecipient to add the duplicated certificate to the truststore
        CryptoSpiException exception = Assertions.assertThrows(CryptoSpiException.class, () -> {
            doLookupForFinalRecipient(finalRecipient1);
            doLookupForFinalRecipient(finalRecipient2);
        });
        MatcherAssert.assertThat(exception.getMessage(), containsString("Duplicate Subject Key Identifier"));
    }

    /**
     * Test that verifies a certificate is overwritten in the truststore when a party certificate is updated
     */
    @Test
    public void testOverwriteCertificate() throws Exception {
        // Initialize the Dynamic Discovery environment
        initializePmodeAndProperties(DYNAMIC_DISCOVERY_PMODE_WITH_SIGN_AND_ENCRYPTION);
        cleanBeforeLookup();

        // Create two certificates with different key pairs for the same CN
        KeyPair keyPair1 = PKIUtil.generateKeyPair();
        KeyPair keyPair2 = PKIUtil.generateKeyPair();
        Date notBefore = DateUtils.addDays(Calendar.getInstance().getTime(), -30);
        Date notAfter = DateUtils.addDays(Calendar.getInstance().getTime(), 30);
        final X509Certificate cert1 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(1),
                "CN=party1,OU=Domibus,O=eDelivery,C=EU", notBefore, notAfter, keyPair1);
        final X509Certificate cert2 = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(2),
                "CN=party1,OU=Domibus,O=eDelivery,C=EU", notBefore, notAfter, keyPair2);

        // Configure the system to return the first certificate when doLookupForFinalRecipient is called
        String finalRecipient = "testRecipient";
        String partyIdentifier = PARTY_NAME1;
        String partyName = expectedDynamicPartyName(partyIdentifier);
        DynamicDiscoveryServicePEPPOLConfigurationMockup.addParticipantConfiguration(finalRecipient, partyIdentifier,
                "peppol-transport-as4-v2_0", new SMPProcessIdentifier("bdx:noprocess", "tc1"), cert1);

        // Call doLookupForFinalRecipient with the specific finalRecipient
        doLookupForFinalRecipient(finalRecipient);

        // The first certificate should be in the store
        X509Certificate storedCert = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName);
        assertNotNull(storedCert, "First certificate should be in the truststore");
        assertEquals(cert1.getSerialNumber(), storedCert.getSerialNumber(),
                "The stored certificate should be the first certificate");

        // Rotate an existing party's certificate. uploadPMode would delete the party and
        // leave an orphan alias, which is intentionally protected against reassignment.
        final DynamicParty persistedOwner = dynamicPartyDao.findDynamicParty(partyName);
        assertNotNull(persistedOwner);
        deleteAllFinalRecipients();
        refreshPmode();
        domibusLocalCacheService.clearAllCaches(false);
        assertEquals(persistedOwner.getEntityId(), dynamicPartyDao.findDynamicParty(partyName).getEntityId());
        assertNotNull(multiDomainPModeProvider.getPartyByName(partyName));

        // Configure the system to return the second certificate when doLookupForFinalRecipient is called
        DynamicDiscoveryServicePEPPOLConfigurationMockup.addParticipantConfiguration(finalRecipient, partyIdentifier,
                "peppol-transport-as4-v2_0", new SMPProcessIdentifier("bdx:noprocess", "tc1"), cert2);

        // Call doLookupForFinalRecipient again with the same finalRecipient
        doLookupForFinalRecipient(finalRecipient);

        // The second certificate should be in the store
        storedCert = multiDomainCertificateProvider.getCertificateFromTruststore(DOMAIN, partyName);
        assertNotNull(storedCert, "Certificate should be in the truststore");
        assertEquals(cert2.getSerialNumber(), storedCert.getSerialNumber(),
                "The stored certificate should be the second certificate");
        assertEquals(persistedOwner.getEntityId(), dynamicPartyDao.findDynamicParty(partyName).getEntityId(),
                "Certificate rotation must update the same dynamic party");
    }
}
