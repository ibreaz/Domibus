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
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeEventListener;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.common.model.configuration.*;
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
import mockit.Expectations;
import mockit.FullVerifications;
import mockit.Injectable;
// import mockit.Tested;
import mockit.integration.junit5.JMockitExtension;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

/**
 * @author Arun Raj, Soumya Chandran
 * @since 3.3
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(JMockitExtension.class)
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

    @Injectable
    ConfigurationDAO configurationDAO;

    @Injectable
    ConfigurationRawDAO configurationRawDAO;

    @Injectable
    EntityManager entityManager;

    @Injectable
    JAXBContext jaxbContextConfig;

    @Injectable
    JMSManager jmsManager;

    @Injectable
    XMLUtil xmlUtil;

    @Injectable
    PModeValidationService pModeValidationService;

    @Injectable
    Configuration configuration;

    @Injectable
    DomainContextProvider domainContextProvider;

    @Injectable
    ProcessPartyExtractorProvider processPartyExtractorProvider;

    @Injectable
    Topic clusterCommandTopic;

    @Injectable
    Domain domain = DomainService.DEFAULT_DOMAIN;

    @Injectable
    SignalService signalService;

    List<PModeEventListener> pModeEventListeners;

    @Injectable
    PullProcessValidator pullProcessValidator;

    @Injectable
    DomibusPropertyProvider domibusPropertyProvider;

    @Injectable
    private MpcService mpcService;

    @Injectable
    UserMessage userMessage;

    @Injectable
    PartyId partyId1;

    @Injectable
    Mpc mpc;

    @Injectable
    ServiceEntity serviceEntity;
    @Injectable
    AgreementRefEntity agreementRef;

    @Injectable
    Process process;
    @Injectable
    ProcessTypePartyExtractor processTypePartyExtractor;
    @Injectable
    Role role1;
    @Injectable
    LegConfiguration legConfiguration;

    @Injectable
    protected SecurityProfileHelper securityProfileHelper;
    @Injectable
    protected SecurityProfileService securityProfileService;

    // @Tested
    CachingPModeProvider cachingPModeProvider;

    @BeforeEach
    public void setUp() {
        // Use the domain mock for the constructor
        cachingPModeProvider = new CachingPModeProvider(domain) {
            // Provide concrete implementations for abstract methods if needed
        };
        // Inject dependencies via ReflectionTestUtils
        ReflectionTestUtils.setField(cachingPModeProvider, "securityProfileHelper", securityProfileHelper);
        ReflectionTestUtils.setField(cachingPModeProvider, "securityProfileService", securityProfileService);
        ReflectionTestUtils.setField(cachingPModeProvider, "configurationDAO", configurationDAO);
        ReflectionTestUtils.setField(cachingPModeProvider, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(cachingPModeProvider, "configurationRawDAO", configurationRawDAO);
//        ReflectionTestUtils.setField(cachingPModeProvider, "entityManager", entityManager);
        ReflectionTestUtils.setField(cachingPModeProvider, "pModeEventListeners", pModeEventListeners);
        // Add more fields as needed

        userMessage = UserMessageSampleUtil.createUserMessage();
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
    public void testGetMpcURIList() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        List<String> result = cachingPModeProvider.getMpcURIList();
        Assertions.assertTrue(result.contains(DEFAULT_MPC_URI), "URI list should contain DefaultMpc URI");
        Assertions.assertTrue(result.contains(ANOTHER_MPC_URI), "URI list should contain AnotherMpc URI");
    }

    @Test
    public void testFindPartyName() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        try {
            cachingPModeProvider.findPartyName(partyId1);
            Assertions.fail("Expected EbMS3Exception due to invalid URI character present!!");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof EbMS3Exception, "Expected EbMS3Exception");
        }
    }

    @Test
    public void testFindPartyName_EmptyPartyType() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException, EbMS3Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        configuration.getBusinessProcesses().getParties().forEach(pmodeParty -> pmodeParty.getIdentifiers().forEach(pmodePartyIdentifier -> pmodePartyIdentifier.setPartyIdType(null)));
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;

            partyId1.getValue();
            result = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:domibus-blue";

            partyId1.getType();
            result = "";
        }};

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
    public void testRefresh() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations() {{
            cachingPModeProvider.configurationDAO.configurationExists();
            result = true;

            cachingPModeProvider.configurationDAO.readEager();
            result = configuration;
        }};

        cachingPModeProvider.refresh();
        assertEquals(configuration, cachingPModeProvider.doGetConfiguration());
    }

    @Test
    public void testGetBusinessProcessRoleFail() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
            domibusPropertyProvider.getBooleanProperty(DOMIBUS_PARTYINFO_ROLES_VALIDATION_ENABLED);
            result = true;
        }};

        try {
            cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/notMyInitiator");
            fail();
        } catch (PModeMismatchException cex) {
            assertEquals("No matching role found with value: http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/notMyInitiator", cex.getMessage());
        }
    }

    @Test
    public void testGetBusinessProcessRoleOk() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        //TODO Use Mocking instead of real Instances
        Role expectedRole = new Role();
        expectedRole.setName("defaultSenderRole");
        expectedRole.setValue("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");

        Role role = cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender");
        assertEquals(expectedRole, role);
    }

    @Test
    public void testGetBusinessProcessRoleNOk() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        Role role = cachingPModeProvider.getBusinessProcessRole("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender123");
        Assertions.assertNull(role);
    }

    @Test
    public void testRetrievePullProcessBasedOnInitiator() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final Set<Party> parties = new HashSet<>(configuration.getBusinessProcesses().getParties());
        final Party red_gw = getPartyByName(parties, "red_gw");
        final Party blue_gw = getPartyByName(parties, "blue_gw");

        new Expectations() {{
            configurationDAO.configurationExists();
            result = true;
            configurationDAO.readEager();
            result = configuration;
        }};

        cachingPModeProvider.init();

        List<Process> pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(red_gw);
        assertEquals(5, pullProcessesByInitiator.size());

        pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(blue_gw);
        assertEquals(0, pullProcessesByInitiator.size());
    }

    @Test
    public void testRetrievePullProcessBasedOnPartyNotInInitiator() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final Set<Party> parties = new HashSet<>(configuration.getBusinessProcesses().getParties());
        final Party white_gw = getPartyByName(parties, "white_gw");
        new Expectations() {{
            configurationDAO.configurationExists();
            result = true;
            configurationDAO.readEager();
            result = configuration;
        }};
        cachingPModeProvider.init();
        List<Process> pullProcessesByInitiator = cachingPModeProvider.findPullProcessesByInitiator(white_gw);
        Assertions.assertNotNull(pullProcessesByInitiator);
    }

    @Test
    public void testRetrievePullProcessBasedOnMpc() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(PULL_PMODE_CONFIG_URI);
        final String mpcName = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPCOne";
        final String emptyMpc = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPCTwo";
        new Expectations() {{
            configurationDAO.configurationExists();
            result = true;
            configurationDAO.readEager();
            result = configuration;
        }};

        cachingPModeProvider.init();
        List<Process> pullProcessesByMpc = cachingPModeProvider.findPullProcessByMpc(mpcName);
        assertEquals(1, pullProcessesByMpc.size());
        assertEquals("tc13Process", pullProcessesByMpc.iterator().next().getName());
        pullProcessesByMpc = cachingPModeProvider.findPullProcessByMpc(emptyMpc);
        assertEquals(1, pullProcessesByMpc.size());
        assertEquals("tc14Process", pullProcessesByMpc.iterator().next().getName());
    }

    @Test
    public void testFindPartyIdByServiceAndAction() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        // Given
        String initiatingPartyId = "domibus-blue";
        List<String> expectedList = new ArrayList<>();
        expectedList.add("domibus-red");
        expectedList.add("domibus-blue");
        expectedList.add("urn:oasis:names:tc:ebcore:partyid-type:unregistered:holodeck-b2b");
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        // When

        List<String> partyIdByServiceAndAction = cachingPModeProvider.findPartiesByInitiatorServiceAndAction(initiatingPartyId, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, null);

        // Then
        assertEquals(expectedList.size(), partyIdByServiceAndAction.size());
        assertTrue(CollectionUtils.containsAll(expectedList, partyIdByServiceAndAction));
    }

    @Test
    public void testFindPushToPartyIdByServiceAndAction() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        // Given
        String initiatingPartyId = "domibus-blue";
        List<String> expectedList = new ArrayList<>();
        expectedList.add("domibus-red");
        expectedList.add("domibus-blue");
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        List<MessageExchangePattern> meps = new ArrayList<>();
        meps.add(MessageExchangePattern.ONE_WAY_PUSH);

        // When
        List<String> partyIdByServiceAndAction = cachingPModeProvider.findPartiesByInitiatorServiceAndAction(initiatingPartyId, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, meps);

        // Then
        assertEquals(expectedList.size(), partyIdByServiceAndAction.size());
        assertTrue(CollectionUtils.containsAll(expectedList, partyIdByServiceAndAction));
    }

    private Party getPartyByName(Set<Party> parties, final String partyName) {
        final Collection<Party> filter = Collections2.filter(parties, party -> partyName.equals(party != null ? party.getName() : null));
        return Lists.newArrayList(filter).get(0);
    }

    @Test
    public void testGetPartyIdType() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        // Given
        String partyIdentifier = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:domibus-de";
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        // When
        String partyIdType = cachingPModeProvider.getPartyIdType(partyIdentifier);

        // Then
        Assertions.assertTrue(StringUtils.isEmpty(partyIdType));
    }

    @Test
    public void testGetPartyIdTypeNull() {
        // Given
        String partyIdentifier = "empty";

        new Expectations(cachingPModeProvider) {
            {
                cachingPModeProvider.doGetConfiguration();
                result = configuration;
            }
        };
        // When
        String partyIdType = cachingPModeProvider.getPartyIdType(partyIdentifier);

        // Then
        Assertions.assertNull(partyIdType);
    }

    @Test
    public void testGetServiceType() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        //Given
        String serviceValue = "bdx:noprocess";
        configuration = loadSamplePModeConfiguration(VALID_PMODE_TEST_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        // When
        String serviceType = cachingPModeProvider.getServiceType(serviceValue);

        // Then
        Assertions.assertTrue(Sets.newHashSet("tc1", "tc2", "tc3").contains(serviceType));
    }

    @Test
    public void testGetServiceTypeNull() {
        // Given
        String serviceValue = "serviceValue";

        new Expectations(cachingPModeProvider) {
            {
                cachingPModeProvider.doGetConfiguration();
                result = configuration;
            }
        };
        // When
        String serviceType = cachingPModeProvider.getServiceType(serviceValue);

        // Then
        Assertions.assertNull(serviceType);
    }

    @Test
    public void testGetGatewayParty() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        assertEquals(configuration.getParty(), cachingPModeProvider.getGatewayParty());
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
    public void testGetMpcByName() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException, EbMS3Exception {
        String expectedMpc = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMpc";
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        String mpcURI = cachingPModeProvider.getMpcByName("defaultMpc").getQualifiedName();

        assertEquals(expectedMpc, mpcURI);
    }

    @Test
    void testGetMpcByNameException() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException, EbMS3Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        Assertions.assertThrows(EbMS3Exception.class, () -> cachingPModeProvider.getMpcByName("no_mpc"));
    }

    @Test
    public void testFindActionName() throws InvocationTargetException, NoSuchMethodException, IllegalAccessException, JAXBException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        try {
            cachingPModeProvider.findActionName("action");
        } catch (PModeMismatchException ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, ex.getEbMS3ErrorCode());
        }
    }

    @Test
    public void testFindMpc() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        try {
            cachingPModeProvider.findMpc("no_mpc");
        } catch (PModeMismatchException ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, ex.getEbMS3ErrorCode());
        }
    }

    @Test
    public void testFindServiceName() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        try {
            cachingPModeProvider.findServiceName(serviceEntity.getValue(), serviceEntity.getType());
        } catch (PModeMismatchException ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, ex.getEbMS3ErrorCode());
        }
    }

    @Test
    public void testFindAgreement() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            agreementRef.getValue();
            result = "test";
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        try {
            cachingPModeProvider.findAgreementName(agreementRef.getValue(), agreementRef.getType());
        } catch (PModeMismatchException ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, ex.getEbMS3ErrorCode());
        }
    }

    @Test
    public void testGetPartyByIdentifier() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        Assertions.assertNull(cachingPModeProvider.getPartyByIdentifier("test"));
    }

    @Test
    public void testGetPartyByName() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        String partyKey = "red_gw";
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        Party party = cachingPModeProvider.getPartyByName(partyKey);
        assertNotNull(party);
    }

    @Test
    public void testGetPartyByName_notFound() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        String partyKey = "notfound";
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        Party party = cachingPModeProvider.getPartyByName(partyKey);
        assertNull(party);
    }

    @Test
    public void testGetLegConfigurationByName() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        String legKey = "pushTestcase1tc1Action";
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        LegConfiguration legConfiguration = cachingPModeProvider.getLegConfigurationByName(legKey);
        assertNotNull(legConfiguration);
    }

    @Test
    public void testGetLegConfigurationByName_failed() throws JAXBException, NoSuchMethodException, IllegalAccessException, InvocationTargetException {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);
        String legKey = "legKeyNotFound";
        String pModeKey = "blue_gw:red_gw:testService1:tc1Action::legKeyNotFound";
        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        LegConfiguration legConfiguration = cachingPModeProvider.getLegConfigurationByName(legKey);
        assertNull(legConfiguration);
    }

    @Test
    public void testFindUserMessageExchangeContextSenderNotProvided() throws JAXBException, InvocationTargetException, NoSuchMethodException, IllegalAccessException {
        MSHRole mshRole1 = MSHRole.SENDING;

        userMessage = UserMessageSampleUtil.createUserMessage();

        userMessage.getPartyInfo().getFrom().setFromPartyId(null);

        EbMS3Exception ex = assertThrows(EbMS3Exception.class, () -> cachingPModeProvider.findUserMessageExchangeContext(userMessage, mshRole1, ProcessingType.PULL, null, null));
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, ex.getEbMS3ErrorCode());
        assertEquals("Mandatory field From PartyId is not provided.", ex.getErrorDetail());
        assertEquals(mshRole1, ex.getMshRole());
    }

    @Test
    public void testFindUserMessageExchangeContextReceiverNotProvided() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_VALIDATION);

        MSHRole mshRole1 = MSHRole.SENDING;

        UserMessage userMessage = UserMessageSampleUtil.createUserMessage();

        userMessage.getPartyInfo().getTo().setToPartyId(null);

        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};

        try {
            cachingPModeProvider.findUserMessageExchangeContext(userMessage, mshRole1, ProcessingType.PULL, null, null);
            Assertions.fail("expected error that receiver party is missing");
        } catch (EbMS3Exception ex) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0003, ex.getEbMS3ErrorCode());
            assertEquals("Mandatory field To PartyId is not provided.", ex.getErrorDetail());
            assertEquals(mshRole1, ex.getMshRole());
        }
    }

    @Test
    public void findReceiverParty_IdNotFound() throws Exception {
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
        new Expectations(cachingPModeProvider) {{

            cachingPModeProvider.findPartyName(partyId1);
            result = expectedException;
        }};
        try {
            cachingPModeProvider.findReceiverParty(userMessage, ProcessingType.PUSH, false);
            Assertions.fail("expected error:" + expectedException.getMessage());
        } catch (EbMS3Exception e) {
            assertEquals(expectedException, e);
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
    public void findSenderRole_OK() throws EbMS3Exception {
        new Expectations(cachingPModeProvider) {{
            userMessage.getPartyInfo().getFrom().getRoleValue();
            result = initiatorRole.getValue();

            cachingPModeProvider.getBusinessProcessRole(initiatorRole.getValue());
            result = initiatorRole;
        }};
        assertEquals(cachingPModeProvider.findSenderRole(userMessage), initiatorRole);
        new FullVerifications() {
        };
    }

    @Test
    public void findReceiverRole_RoleNotProvided() {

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
    public void findReceiverRole_OK() throws EbMS3Exception {
        new Expectations(cachingPModeProvider) {{
            userMessage.getPartyInfo().getTo().getRoleValue();
            result = responderRole.getValue();

            cachingPModeProvider.getBusinessProcessRole(responderRole.getValue());
            result = responderRole;
        }};

        assertEquals(cachingPModeProvider.findReceiverRole(userMessage), responderRole);

        new FullVerifications() {
        };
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
    public void getAllLegConfigurations() throws Exception {
        configuration = loadSamplePModeConfiguration(VALID_PMODE_CONFIG_URI);

        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
        LegConfigurationPerMpc allLegConfigurations = cachingPModeProvider.getAllLegConfigurations();
        assertEquals(1, allLegConfigurations.entrySet().size());

        new FullVerifications() {
        };
    }

    @Test
    public void testGetPartyByName_concurrentModification_issue() throws Exception {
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

        new Expectations(cachingPModeProvider) {{
            cachingPModeProvider.doGetConfiguration();
            result = configuration;
        }};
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
                //do nothing
            }
        });

        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            int i = 0;
            try {
                startLatch.await();
                while (i++ < 10) {
                    cachingPModeProvider.getPartyByName("party-888");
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

}
