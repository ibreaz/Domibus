package eu.domibus.core.pmode.provider;

import com.google.common.collect.Collections2;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.ebms3.MessageExchangePattern;
import eu.domibus.api.jms.JMSManager;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.*;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.message.pull.PullProcessValidator;
import eu.domibus.core.pmode.*;
import eu.domibus.core.pmode.validation.PModeValidationService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.PModeMismatchException;
import eu.domibus.test.common.PojoInstaciatorUtil;
import eu.domibus.test.common.UserMessageSampleUtil;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.jms.Topic;
import jakarta.persistence.EntityManager;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

// import mockit.Tested;

/**
 * @author Arun Raj, Soumya Chandran
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
public class CachingPModeProviderTest {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CachingPModeProviderTest.class);

    private static final String VALID_PMODE_CONFIG_URI = "samplePModes/domibus-configuration-valid.xml";
    private static final String VALID_PMODE_VALIDATION = "samplePModes/domibus-configuration-valid_green.xml";
    private static final String VALID_PMODE_TEST_CONFIG_URI = "samplePModes/domibus-configuration-valid-testservice.xml";
    private static final String PULL_PMODE_CONFIG_URI = "samplePModes/domibus-pmode-with-pull-processes.xml";
    private static final String DEFAULT_MPC_URI = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMpc";
    private static final String ANOTHER_MPC_URI = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/anotherMpc";


    // Values for findLeg tests
    final String senderParty = "blue_gw";
    final String receiverParty = "red_gw";
    final String agreement = "agreement1110";
    final String service = "noSecService";
    final String action = "noSecAction";
    final Role initiatorRole = new Role("defaultSenderRole", "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
    final Role responderRole = new Role("defaultReceiverRole", "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver");
    final ProcessTypePartyExtractor pushProcessPartyExtractor = new PushProcessPartyExtractor(senderParty, receiverParty);

    @Mock
    ConfigurationDAO configurationDAO;
    @Mock
    ConfigurationRawDAO configurationRawDAO;
    @Mock
    EntityManager entityManager;
    @Mock
    JAXBContext jaxbContextConfig;
    @Mock
    JMSManager jmsManager;
    @Mock
    XMLUtil xmlUtil;
    @Mock
    PModeValidationService pModeValidationService;
    @Mock
    Configuration configuration;
    @Mock
    DomainContextProvider domainContextProvider;
    @Mock
    ProcessPartyExtractorProvider processPartyExtractorProvider;
    @Mock
    Topic clusterCommandTopic;
    @Mock
    Domain domain;
    @Mock
    SignalService signalService;
    @Mock
    PullProcessValidator pullProcessValidator;
    @Mock
    DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private MpcService mpcService;
    @Mock
    UserMessage userMessage;
    @Mock
    PartyId partyId1;
    @Mock
    Mpc mpc;
    @Mock
    ServiceEntity serviceEntity;
    @Mock
    AgreementRefEntity agreementRef;
    @Mock
    Process process;
    @Mock
    ProcessTypePartyExtractor processTypePartyExtractor;
    @Mock
    Role role1;
    @Mock
    LegConfiguration legConfiguration;
    @Mock
    protected SecurityProfileHelper securityProfileHelper;
    @Mock
    protected SecurityProfileService securityProfileService;
    CachingPModeProvider cachingPModeProvider;

    private static final String DYNAMIC_DISCOVERY_PARTY_NAME = "domibus-blue";

    @BeforeEach
    public void setUp() {
        cachingPModeProvider = org.mockito.Mockito.spy(new CachingPModeProvider(domain) {
            // Provide concrete implementations for abstract methods if needed
        });
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "securityProfileHelper", securityProfileHelper);
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "securityProfileService", securityProfileService);
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "configurationDAO", configurationDAO);
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "domibusPropertyProvider", domibusPropertyProvider);
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "configurationRawDAO", configurationRawDAO);
    }

    public Configuration loadSamplePModeConfiguration(String samplePModeFileRelativeURI) throws JAXBException, NoSuchMethodException, InvocationTargetException, IllegalAccessException {
        LOG.debug("Inside sample PMode configuration");
        InputStream xmlStream = getClass().getClassLoader().getResourceAsStream(samplePModeFileRelativeURI);
        JAXBContext jaxbContext = JAXBContext.newInstance(Configuration.class);

        Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
        configuration = (Configuration) unmarshaller.unmarshal(xmlStream);
        Method m = configuration.getClass().getDeclaredMethod("preparePersist");
        m.setAccessible(true);
        m.invoke(configuration);

        return configuration;
    }

    @Test
    public void testGetMpcURIList() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        org.mockito.Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();

        List<String> result = cachingPModeProvider.getMpcURIList();
        Assertions.assertTrue(result.contains(DEFAULT_MPC_URI), "URI list should contain DefaultMpc URI");
        Assertions.assertTrue(result.contains(ANOTHER_MPC_URI), "URI list should contain AnotherMpc URI");
    }

    @Test
    public void testFindPartyName() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        org.mockito.Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();

        try {
            cachingPModeProvider.findPartyName(partyId1);
            Assertions.fail("Expected EbMS3Exception due to invalid URI character present!!");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof EbMS3Exception, "Expected EbMS3Exception");
        }
    }

    @Test
    public void testFindPartyName_EmptyPartyType() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        configuration.getBusinessProcesses().getParties().forEach(pmodeParty -> pmodeParty.getIdentifiers().forEach(pmodePartyIdentifier -> pmodePartyIdentifier.setPartyIdType(null)));
        // the identifier must carry the party value the pMode declares, with no type
        when(partyId1.getValue()).thenReturn("urn:oasis:names:tc:ebcore:partyid-type:unregistered:domibus-blue");

        org.mockito.Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();

        Assertions.assertEquals("blue_gw", cachingPModeProvider.findPartyName(partyId1));
    }

//    @Test
//    public void testFindPartyNameConcurrentModificationSafe() throws Exception {
//        CountDownLatch identifiersRequested = new CountDownLatch(1);
//        CountDownLatch resumeIteration = new CountDownLatch(1);
//        BlockingParty blockingParty = new BlockingParty(identifiersRequested, resumeIteration);
//        blockingParty.setName("blockingParty");
//        Identifier blockingIdentifier = buildIdentifier("urn:test:blocking", "http://example.com/type");
//        blockingParty.setIdentifiers(new ArrayList<>(Collections.singletonList(blockingIdentifier)));
//
//        List<Party> parties = new ArrayList<>();
//        parties.add(blockingParty);
//
//        new Expectations(cachingPModeProvider) {{
//            cachingPModeProvider.doGetConfiguration();
//            result = configuration;
//            minTimes = 1;
//
//            partyId1.getValue();
//            result = blockingIdentifier.getPartyId();
//            minTimes = 0;
//
//            partyId1.getType();
//            result = blockingIdentifier.getPartyIdType().getValue();
//            minTimes = 0;
//        }};
//
//        ExecutorService executor = Executors.newSingleThreadExecutor();
//        try {
//            Future<String> partyName = executor.submit(() -> cachingPModeProvider.findPartyName(partyId1));
//
//            assertTrue(identifiersRequested.await(5, TimeUnit.SECONDS), "findPartyName should access identifiers");
//
//            parties.add(buildParty("concurrentParty", "urn:test:concurrent", blockingIdentifier.getPartyIdType().getValue()));
//
//            resumeIteration.countDown();
//
//            assertEquals(blockingParty.getName(), partyName.get(5, TimeUnit.SECONDS));
//        } finally {
//            resumeIteration.countDown();
//            executor.shutdownNow();
//        }
//    }

    @Test
    public void testRefresh() throws Exception {
        // Unit fixture executes the work; real connection/transaction ordering is covered by PModeLockOrderingIT.
        final eu.domibus.core.multitenancy.lock.SynchronizedTransactionService transactions =
                org.mockito.Mockito.mock(eu.domibus.core.multitenancy.lock.SynchronizedTransactionService.class);
        org.mockito.Mockito.when(transactions.execute(org.mockito.Mockito.any(), org.mockito.Mockito.any(), org.mockito.Mockito.any()))
                .thenAnswer(invocation -> {
                    synchronized (invocation.getArgument(0)) {
                        return ((java.util.function.Supplier<?>) invocation.getArgument(1)).get();
                    }
                });
        org.springframework.test.util.ReflectionTestUtils.setField(cachingPModeProvider, "synchronizedTransactionService", transactions);
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(configurationDAO.readEager()).thenReturn(configuration);
        cachingPModeProvider.refresh();
        Assertions.assertEquals(configuration, cachingPModeProvider.doGetConfiguration());
    }

    @Test
    public void testGetBusinessProcessRoleFail() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED)).thenReturn(true);
        PModeMismatchException ex = Assertions.assertThrows(PModeMismatchException.class, () ->
            cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/notMyInitiator")
        );
        Assertions.assertEquals("No matching role found with value: http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/notMyInitiator", ex.getMessage());
    }

    @Test
    public void testGetBusinessProcessRoleOk() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        Role expectedRole = new Role();
        expectedRole.setName("defaultSenderRole");
        expectedRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
        Role role = cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
        Assertions.assertEquals(expectedRole, role);
    }

    @Test
    public void testGetBusinessProcessRoleNOk() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        Role role = cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender123");
        Assertions.assertNull(role);
    }

    @Test
    public void testRetrievePullProcessBasedOnInitiator() throws Exception {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final Set<Party> parties = new HashSet<>(configuration.getBusinessProcesses().getParties());
        final Party red_gw = getPartyByName(parties, "red_gw");
        final Party blue_gw = getPartyByName(parties, "blue_gw");
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(configurationDAO.readEager()).thenReturn(configuration);
        cachingPModeProvider.init();
        List<Process> pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(red_gw);
        Assertions.assertEquals(5, pullProcessesByInitiator.size());
        pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(blue_gw);
        Assertions.assertEquals(0, pullProcessesByInitiator.size());
    }

    @Test
    public void testRetrievePullProcessBasedOnPartyNotInInitiator() throws Exception {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final Set<Party> parties = new HashSet<>(configuration.getBusinessProcesses().getParties());
        final Party white_gw = getPartyByName(parties, "white_gw");
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(configurationDAO.readEager()).thenReturn(configuration);
        cachingPModeProvider.init();
        List<Process> pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(white_gw);
        Assertions.assertNotNull(pullProcessesByInitiator);
    }

    @Test
    public void testRetrievePullProcessBasedOnMpc() throws Exception {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final String mpcName = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPCOne";
        final String emptyMpc = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPCTwo";
        when(configurationDAO.configurationExists()).thenReturn(true);
        when(configurationDAO.readEager()).thenReturn(configuration);
        cachingPModeProvider.init();
        List<Process> pullProcessesByMpc = cachingPModeProvider.findPullProcessByMpc(mpcName);
        Assertions.assertEquals(1, pullProcessesByMpc.size());
        Assertions.assertEquals("tc13Process", pullProcessesByMpc.getFirst().getName());
        pullProcessesByMpc = cachingPModeProvider.findPullProcessByMpc(emptyMpc);
        Assertions.assertEquals(1, pullProcessesByMpc.size());
        Assertions.assertEquals("tc14Process", pullProcessesByMpc.getFirst().getName());
    }

    @Test
    public void testFindPartyIdByServiceAndAction() throws Exception {
        String initiatingPartyId = "domibus-blue";
        List<String> expectedList = new ArrayList<>();
        expectedList.add("domibus-red");
        expectedList.add("domibus-blue");
        expectedList.add("urn:oasis:names:tc:ebcore:partyid-type:unregistered:holodeck-b2b");
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        List<String> partyIdByServiceAndAction = cachingPModeProvider.findPartiesByInitiatorServiceAndAction(initiatingPartyId, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, null);
        Assertions.assertEquals(expectedList.size(), partyIdByServiceAndAction.size());
        Assertions.assertTrue(org.apache.commons.collections4.CollectionUtils.containsAll(expectedList, partyIdByServiceAndAction));
    }

    @Test
    public void testFindPushToPartyIdByServiceAndAction() throws Exception {
        String initiatingPartyId = "domibus-blue";
        List<String> expectedList = new ArrayList<>();
        expectedList.add("domibus-red");
        expectedList.add("domibus-blue");
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        List<MessageExchangePattern> meps = new ArrayList<>();
        meps.add(MessageExchangePattern.ONE_WAY_PUSH);
        List<String> partyIdByServiceAndAction = cachingPModeProvider.findPartiesByInitiatorServiceAndAction(initiatingPartyId, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, meps);
        Assertions.assertEquals(expectedList.size(), partyIdByServiceAndAction.size());
        Assertions.assertTrue(org.apache.commons.collections4.CollectionUtils.containsAll(expectedList, partyIdByServiceAndAction));
    }

    private Party getPartyByName(Set<Party> parties, final String partyName) {
        final Collection<Party> filter = Collections2.filter(parties, party -> partyName.equals(party != null ? party.getName() : null));
        return filter.stream().toList().get(0);
    }

    @Test
    public void testGetPartyIdType() throws Exception {
        String partyIdentifier = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:domibus-de";
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        String partyIdType = cachingPModeProvider.getPartyIdType(partyIdentifier);
        Assertions.assertTrue(org.apache.commons.lang3.StringUtils.isEmpty(partyIdType));
    }

    @Test
    public void testGetPartyIdTypeNull() throws Exception {
        // Given
        String partyIdentifier = "empty";

        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        // When
        String partyIdType = cachingPModeProvider.getPartyIdType(partyIdentifier);

        // Then
        Assertions.assertNull(partyIdType);
    }

    @Test
    public void testGetServiceType() throws Exception {
        //Given
        String serviceValue = "bdx:noprocess";
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        Mockito.doReturn(configuration).when(cachingPModeProvider).doGetConfiguration();
        String serviceType = cachingPModeProvider.getServiceType(serviceValue);
        Assertions.assertTrue(Sets.newHashSet("tc1", "tc2", "tc3").contains(serviceType));
    }

    @Test
    void testGetServiceTypeNull() throws Exception {
        // Given
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        String serviceValue = "serviceValue";

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doReturn(configuration)
                .when(spyProvider)
                .doGetConfiguration();

        // When
        String serviceType = spyProvider.getServiceType(serviceValue);

        // Then
        Assertions.assertNull(serviceType);
    }

    @Test
    void testGetGatewayParty()
            throws JAXBException, NoSuchMethodException,
            IllegalAccessException, InvocationTargetException {

        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doReturn(configuration)
                .when(spyProvider)
                .doGetConfiguration();

        // Then
        assertEquals(configuration.getParty(), spyProvider.getGatewayParty());
    }

    @Test
    public void testMatchInitiator() {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "initiatorParties{[name:initiator1];[name:initiator2]}");
        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor(null, "initiator1");
        Assertions.assertTrue(cachingPModeProvider.matchInitiator(process, processTypePartyExtractor.getSenderParty()));
    }

    @Test
    public void testMatchInitiatorNot() {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "initiatorParties{[name:initiator1];[name:initiator2]}");
        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor(null, "nobodywho");
        Assertions.assertFalse(cachingPModeProvider.matchInitiator(process, processTypePartyExtractor.getSenderParty()));
    }

    @Test
    public void testMatchInitiatorAllowEmpty() throws NoSuchFieldException {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "mep[name:twoway]");
        Field dynamicInitiatorField = Process.class.getDeclaredField("dynamicInitiator");
        dynamicInitiatorField.setAccessible(true);
        ReflectionTestUtils.setField(process, dynamicInitiatorField.getName(), true);

        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor(null, "nobodywho");
        Assertions.assertTrue(cachingPModeProvider.matchInitiator(process, processTypePartyExtractor.getSenderParty()));
    }

    @Test
    public void testMatchInitiator_dynamic() throws NoSuchFieldException {

        Process process = PojoInstaciatorUtil.instanciate(Process.class, "mep[name:twoway]");
        Field dynamicInitiatorField = Process.class.getDeclaredField("dynamicInitiator");
        dynamicInitiatorField.setAccessible(true);
        ReflectionTestUtils.setField(process, dynamicInitiatorField.getName(), true);

        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor(null, "nobodywho");
        Assertions.assertTrue(cachingPModeProvider.matchInitiator(process, processTypePartyExtractor.getSenderParty()));
    }

    @Test
    public void testMatchResponder() {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "responderParties{[name:responder1];[name:responder2]}");
        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor("responder1", null);
        Assertions.assertTrue(cachingPModeProvider.matchResponder(process, processTypePartyExtractor.getReceiverParty()));
    }

    @Test
    public void testMatchResponderNot() {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "responderParties{[name:responder1];[name:responder2]}");
        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor("nobody", null);
        Assertions.assertFalse(cachingPModeProvider.matchResponder(process, processTypePartyExtractor.getReceiverParty()));
    }

    @Test
    public void testMatchResponderEmpty() {
        Process process = PojoInstaciatorUtil.instanciate(Process.class, "mep[name:twoway]");
        ProcessTypePartyExtractor processTypePartyExtractor = new PullProcessPartyExtractor("nobody", null);
        Assertions.assertFalse(cachingPModeProvider.matchResponder(process, processTypePartyExtractor.getReceiverParty()));
    }

    @Test
    public void testFindUserMessageExchangeContextSenderNotProvided() {
        MSHRole mshRole1 = MSHRole.SENDING;

        userMessage = UserMessageSampleUtil.createUserMessage();

        userMessage.getPartyInfo().getFrom().setFromPartyId(null);

        EbMS3Exception ex = assertThrows(EbMS3Exception.class, () -> cachingPModeProvider.findUserMessageExchangeContext(userMessage, mshRole1, ProcessingType.PULL, null, null));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, ex.getEbMS3ErrorCode());
        assertEquals("Mandatory field From PartyId is not provided.", ex.getErrorDetail());
        assertEquals(mshRole1, ex.getMshRole());
    }

    @Test
    void testFindUserMessageExchangeContextReceiverNotProvided() throws JAXBException, InvocationTargetException, NoSuchMethodException, IllegalAccessException {

        configuration = loadSamplePModeConfiguration(VALID_PMODE_VALIDATION);

        MSHRole mshRole1 = MSHRole.SENDING;

        UserMessage userMessage = UserMessageSampleUtil.createUserMessage();
        userMessage.getPartyInfo().getTo().setToPartyId(null);

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doReturn(configuration)
                .when(spyProvider)
                .doGetConfiguration();

        try {
            spyProvider.findUserMessageExchangeContext(
                    userMessage,
                    mshRole1,
                    ProcessingType.PULL,
                    null,
                    null
            );
            Assertions.fail("expected error that receiver party is missing");
        } catch (EbMS3Exception ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, ex.getEbMS3ErrorCode());
            assertEquals("Mandatory field To PartyId is not provided.", ex.getErrorDetail());
            assertEquals(mshRole1, ex.getMshRole());
        }
    }

    @Test
    void findReceiverParty_IdNotFound() throws Exception {

        userMessage = UserMessageSampleUtil.createUserMessage();

        final Set<PartyId> toPartyId = new HashSet<>();
        PartyId partyId1 = new PartyId();
        partyId1.setValue("domibus-red");
        toPartyId.add(partyId1);

        userMessage.getPartyInfo().getTo().setToPartyId(partyId1);

        Exception expectedException = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("No matching party found for type [] and value []")
                .build();

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doThrow(expectedException)
                .when(spyProvider)
                .findPartyName(partyId1);

        try {
            spyProvider.findReceiverParty(userMessage, ProcessingType.PUSH, false);
            Assertions.fail("expected error:" + expectedException.getMessage());
        } catch (EbMS3Exception e) {
            Assertions.assertInstanceOf(EbMS3Exception.class, e);
        }
    }

    @Test
    public void findSenderRole_RoleNotProvided() throws Exception {

        userMessage = UserMessageSampleUtil.createUserMessage();

        userMessage.getPartyInfo().getFrom().getFromRole().setValue(" ");


        try {
            cachingPModeProvider.findSenderRole(userMessage);
            Assertions.fail("expected error that sender role should be provided");
        } catch (PModeMismatchException e) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, e.getEbMS3ErrorCode());
            assertEquals("Mandatory field From Role is not provided.", e.getErrorDetail());
        }
    }

    @Test
    void findSenderRole_OK() throws EbMS3Exception {
        userMessage = UserMessageSampleUtil.createUserMessage();
        userMessage.getPartyInfo().getFrom().getFromRole().setValue(initiatorRole.getValue());

        Mockito.doReturn(initiatorRole).when(cachingPModeProvider).getBusinessProcessRole(initiatorRole.getValue());

        assertEquals(initiatorRole, cachingPModeProvider.findSenderRole(userMessage));

        Mockito.verify(cachingPModeProvider).getBusinessProcessRole(initiatorRole.getValue());
    }

    @Test
    public void findReceiverRole_RoleNotProvided() {
        userMessage = UserMessageSampleUtil.createUserMessage();
        userMessage.getPartyInfo().getTo().getToRole().setValue(" ");
        try {
            cachingPModeProvider.findReceiverRole(userMessage);
            Assertions.fail("expected error that responder role should be provided");
        } catch (PModeMismatchException e) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, e.getEbMS3ErrorCode());
            assertEquals("Mandatory field To Role is not provided.", e.getErrorDetail());
        }
    }

    @Test
    void findReceiverRole_OK() throws EbMS3Exception {
        userMessage = UserMessageSampleUtil.createUserMessage();
        userMessage.getPartyInfo().getTo().getToRole().setValue(responderRole.getValue());

        Mockito.doReturn(responderRole).when(cachingPModeProvider).getBusinessProcessRole(responderRole.getValue());

        assertEquals(responderRole, cachingPModeProvider.findReceiverRole(userMessage));

        Mockito.verify(cachingPModeProvider).getBusinessProcessRole(responderRole.getValue());
    }

    @Test
    public void isPartyIdTypeMatching() {
        assertTrue(cachingPModeProvider.isPartyIdTypeMatching(null, null));
        assertTrue(cachingPModeProvider.isPartyIdTypeMatching("", null));
        assertTrue(cachingPModeProvider.isPartyIdTypeMatching(null, ""));
        assertTrue(cachingPModeProvider.isPartyIdTypeMatching("", ""));
        assertTrue(cachingPModeProvider.isPartyIdTypeMatching("testidType", "TESTIDTYPE"));
        assertFalse(cachingPModeProvider.isPartyIdTypeMatching("testidType1", "TESTIDTYPE2"));

    }

    @Test
    void getAllLegConfigurations() throws Exception {

        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doReturn(configuration)
                .when(spyProvider)
                .doGetConfiguration();

        LegConfigurationPerMpc allLegConfigurations = spyProvider.getAllLegConfigurations();

        assertEquals(1, allLegConfigurations.entrySet().size());

        Mockito.verify(spyProvider).doGetConfiguration();
    }

    @Test
    void testGetPartyByName_concurrentModification_issue() throws Exception {

        List<Party> parties = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            Party p = new Party();
            p.setName("party-" + i);
            parties.add(p);
        }

        BusinessProcesses businessProcesses = new BusinessProcesses();
        businessProcesses.setParties(parties);

        Configuration configuration = new Configuration();
        configuration.setBusinessProcesses(businessProcesses);

        // cachingPModeProvider is already a spy created in the setup
        CachingPModeProvider spyProvider = cachingPModeProvider;

        Mockito.doReturn(configuration)
                .when(spyProvider)
                .doGetConfiguration();

        CountDownLatch startLatch = new CountDownLatch(1);

        Thread remover = new Thread(() -> {
            try {
                int i = 0;
                startLatch.await();
                while (i++ < 10) {
                    parties.removeLast(); // Remove party2
                    LOG.debug("Remove party");
                }
            } catch (InterruptedException ignored) {
                // do nothing
            }
        });

        AtomicReference<Throwable> error = new AtomicReference<>();

        Thread reader = new Thread(() -> {
            int i = 0;
            try {
                startLatch.await();
                while (i++ < 10) {
                    spyProvider.getPartyByName("party-888");
                }
            } catch (Exception e) {
                error.set(e);
            }
        });

        remover.start();
        reader.start();
        startLatch.countDown();

        remover.join();
        reader.join();

        if (error.get() != null) {
            fail("Unexpected exception: " + error.get());
        }
    }

    @Test
    public void isDynamicPartyForPartyAddedByDynamicDiscovery() {
        //GIVEN
        Mockito.doReturn(buildParty(true)).when(cachingPModeProvider).getPartyByName(DYNAMIC_DISCOVERY_PARTY_NAME);

        //WHEN
        boolean dynamic = cachingPModeProvider.isDynamicParty(DYNAMIC_DISCOVERY_PARTY_NAME);

        //THEN
        assertTrue(dynamic, "A party added by the dynamic discovery process should be reported as dynamic");
    }

    @Test
    public void isDynamicPartyForStaticallyConfiguredParty() {
        //GIVEN
        Mockito.doReturn(buildParty(false)).when(cachingPModeProvider).getPartyByName(DYNAMIC_DISCOVERY_PARTY_NAME);

        //WHEN
        boolean dynamic = cachingPModeProvider.isDynamicParty(DYNAMIC_DISCOVERY_PARTY_NAME);

        //THEN
        assertFalse(dynamic, "A party configured in the PMode file should not be reported as dynamic");
    }

    @Test
    public void isDynamicPartyForPartyMissingFromThePMode() {
        //GIVEN
        Mockito.doReturn(null).when(cachingPModeProvider).getPartyByName(DYNAMIC_DISCOVERY_PARTY_NAME);

        //WHEN
        boolean dynamic = cachingPModeProvider.isDynamicParty(DYNAMIC_DISCOVERY_PARTY_NAME);

        //THEN
        assertFalse(dynamic, "A party that is not present in the PMode should not be reported as dynamic");
    }

    @Test
    public void isDynamicPartyWithoutPartyName() {
        //WHEN
        boolean dynamic = cachingPModeProvider.isDynamicParty(null);

        //THEN
        assertFalse(dynamic, "No party can be resolved without a party name");
        Mockito.verify(cachingPModeProvider, Mockito.never()).getPartyByName(Mockito.anyString());
    }

    private Party buildParty(boolean dynamic) {
        Party party = new Party();
        party.setName(DYNAMIC_DISCOVERY_PARTY_NAME);
        party.setDynamic(dynamic);
        return party;
    }
}
