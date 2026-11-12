package eu.domibus.core.pmode.provider;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.property.DomibusPropertyManager;
import eu.domibus.common.model.configuration.Identifier;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.party.PartyResponseRo;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryPModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.MessageTestUtility;
import eu.domibus.web.rest.PModeResource;
import eu.domibus.web.rest.PartyResource;
import eu.domibus.web.rest.ro.PartyFilterRequestRO;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Silvia Perpegel
 * @since 5.2
 */
public class DynamicDiscoveryPModeProviderTestIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryPModeProviderTestIT.class);

    @Autowired
    private DomainContextProvider domainContextProvider;

    @Autowired
    private DomibusPropertyManager domibusPropertyProvider;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PModeProvider pmodeProvider;

    @Autowired
    private PartyService partyService;

    @Autowired
    private PModeResource adminGui;

    @Autowired
    private PartyResource partyResource;

    @Autowired
    private DynamicPartyNameGenerator dynamicPartyNameGenerator;

    final private MessageTestUtility messageTestUtility = new MessageTestUtility();
    final String selfParty = "domibus-blue";
    final String selfPartyName = "blue_gw";

    @BeforeEach
    public void setUp() throws Exception {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
    }

    @AfterEach
    public void clean() {
        domibusPropertyProvider.setProperty(domainContextProvider.getCurrentDomain(), DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "false");
    }

    @Test
    public void testAddingDynamicPartyWithDynamicSender() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup - default pmode with an additional process with blue_gw as responder party
        setupPmodeWithDynamicInitiatorProcess();

        // act - simulate receiving a message from a yet unknown dynamic party (yellow_gw)
        final String partyIdentifier = "yellow_gw";
        final String dynamicPartyName = expectedDynamicPartyName(partyIdentifier);
        simulateReceivingPushMessageFromDynamicParty(partyIdentifier);

        // assert - yellow_gw dynamic party is added to pmode parties
        List<Party> allPartiesInPmode = pmodeProvider.findAllParties();
        Party dynParty = allPartiesInPmode.stream().filter(p -> p.getName().equals(dynamicPartyName)).findFirst().orElse(null);
        assertNotNull(dynParty, "Dynamic party " + dynamicPartyName + " should be added to pmode parties");
        assertTrue(dynParty.isDynamic(), "Dynamic party should be marked as dynamic");
        assertEquals(partyIdentifier, dynParty.getIdentifiers().get(0).getPartyId(), "Internal naming must not change the protocol identity");
        assertEquals("msh_endpoint", dynParty.getEndpoint(), "Dynamic party endpoint should be a placeholder");

        List<PartyResponseRo> allParties = partyResource.listParties(new PartyFilterRequestRO()); // pmode parties exposed via the party resource
        assertEquals(3, allParties.size(), "3 parties should be present in pmode after update");
        assertTrue(allParties.stream().anyMatch(p -> p.isDynamic() && p.getName().equals(dynamicPartyName)), "Generated dynamic party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("blue_gw")), "blue_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("red_gw")), "red_gw static party should be present");
    }

    @Test
    public void testDynamicDiscoveryMustNotOverwriteStaticParty() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup: blue_gw is configured as a static party with identifier domibus-blue
        setupPmodeWithDynamicInitiatorProcess();

        // verify initial static state of blue_gw
        List<Party> initialParties = pmodeProvider.findAllParties();
        Party initialBlueGw = initialParties.stream().filter(p -> p.getName().equals(selfPartyName)).findFirst().orElse(null);
        assertNotNull(initialBlueGw, "Static party blue_gw should exist initially");
        assertFalse(initialBlueGw.isDynamic(), "blue_gw should initially be static");
        assertEquals(selfParty, initialBlueGw.getIdentifiers().get(0).getPartyId(), "blue_gw identifier should initially be domibus-blue");

        // A name-only collision now registers a separate dynamic sender without changing the static party.
        simulateReceivingPushMessageFromDynamicParty(selfPartyName);
        assertFalse(pmodeProvider.findAllProcesses().stream()
                .filter(process -> process.getName().equals("tc1DynamicProcess"))
                .flatMap(process -> process.getInitiatorParties().stream())
                .anyMatch(party -> party.getName().equals(selfPartyName)),
                "The unrelated static party must not be added as a dynamic initiator");

        // assert in-memory: blue_gw must still be static and retain its original identifier
        Party blueGwAfter = pmodeProvider.findAllParties().stream().filter(p -> p.getName().equals(selfPartyName)).findFirst().orElse(null);
        assertNotNull(blueGwAfter, "Static party blue_gw should still exist in pmode");
        assertFalse(blueGwAfter.isDynamic(), "blue_gw must remain static and NOT be converted to dynamic");
        assertEquals(selfParty, blueGwAfter.getIdentifiers().get(0).getPartyId(), "blue_gw identifier must remain domibus-blue and NOT be overwritten");

        // assert database: blue_gw row in TB_PM_PARTY must have IS_DYNAMIC = false and retain its identifier
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        Boolean isDynamicInDb = jdbcTemplate.queryForObject(
                "SELECT IS_DYNAMIC FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", Boolean.class, selfPartyName);
        assertFalse(Boolean.TRUE.equals(isDynamicInDb), "blue_gw in TB_PM_PARTY must have IS_DYNAMIC = false (0)");

        String identifierInDb = jdbcTemplate.queryForObject(
                "SELECT pi.PARTY_ID FROM test_domain1.TB_PM_PARTY_IDENTIFIER pi " +
                        "JOIN test_domain1.TB_PM_PARTY p ON pi.FK_PARTY = p.ID_PK " +
                        "WHERE p.NAME = ?", String.class, selfPartyName);
        assertEquals(selfParty, identifierInDb, "blue_gw identifier in TB_PM_PARTY_IDENTIFIER must remain domibus-blue");

        // assert that subsequent messages using the real static identifier (domibus-blue) still work properly!
        final UserMessage validMessage = messageTestUtility.createSampleDefaultUserMessage();
        validMessage.getPartyInfo().getTo().getToPartyId().setValue(selfParty);
        validMessage.getPartyInfo().getFrom().getFromPartyId().setValue("domibus-red");
        validMessage.setMessageId("validMessage" + System.currentTimeMillis());
        assertNotNull(pmodeProvider.findUserMessageExchangeContext(validMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO),
                "Subsequent message with valid static parties must succeed because static identifiers were preserved");
    }

    @Test
    public void testDynamicDiscoveryMustNotOverwriteStaticPartnerParty() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup: red_gw is configured as a static partner party with identifier domibus-red
        setupPmodeWithDynamicInitiatorProcess();
        final String staticPartnerPartyName = "red_gw";
        final String staticPartnerIdentifier = "domibus-red";

        // verify initial static state of red_gw
        List<Party> initialParties = pmodeProvider.findAllParties();
        Party initialRedGw = initialParties.stream().filter(p -> p.getName().equals(staticPartnerPartyName)).findFirst().orElse(null);
        assertNotNull(initialRedGw, "Static party red_gw should exist initially");
        assertFalse(initialRedGw.isDynamic(), "red_gw should initially be static");
        assertEquals(staticPartnerIdentifier, initialRedGw.getIdentifiers().get(0).getPartyId(), "red_gw identifier should initially be domibus-red");
        final String initialEndpoint = initialRedGw.getEndpoint();

        simulateReceivingPushMessageFromDynamicParty(staticPartnerPartyName);

        // An actual identity match must reuse the static party without changing its endpoint.
        final String staticPartnerType = initialRedGw.getIdentifiers().get(0).getPartyIdType().getValue();
        Party redGwReturned = createOrUpdateParty(staticPartnerIdentifier, staticPartnerType, "http://malicious-overwrite:8080/msh", null);
        assertSame(initialRedGw, redGwReturned);
        persistAndSignal(redGwReturned);

        // assert in-memory: red_gw must still be static and retain its original identifier and endpoint
        Party redGwAfter = pmodeProvider.findAllParties().stream().filter(p -> p.getName().equals(staticPartnerPartyName)).findFirst().orElse(null);
        assertNotNull(redGwAfter, "Static party red_gw should still exist in pmode");
        assertFalse(redGwAfter.isDynamic(), "red_gw must remain static and NOT be converted to dynamic");
        assertEquals(staticPartnerIdentifier, redGwAfter.getIdentifiers().get(0).getPartyId(), "red_gw identifier must remain domibus-red and NOT be overwritten");
        assertEquals(initialEndpoint, redGwAfter.getEndpoint(), "red_gw endpoint must remain unchanged and NOT be overwritten");

        // assert database: red_gw row in TB_PM_PARTY must have IS_DYNAMIC = false and retain its identifier and endpoint
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        Boolean isDynamicInDb = jdbcTemplate.queryForObject(
                "SELECT IS_DYNAMIC FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", Boolean.class, staticPartnerPartyName);
        assertFalse(Boolean.TRUE.equals(isDynamicInDb), "red_gw in TB_PM_PARTY must have IS_DYNAMIC = false (0)");

        String identifierInDb = jdbcTemplate.queryForObject(
                "SELECT pi.PARTY_ID FROM test_domain1.TB_PM_PARTY_IDENTIFIER pi " +
                        "JOIN test_domain1.TB_PM_PARTY p ON pi.FK_PARTY = p.ID_PK " +
                        "WHERE p.NAME = ?", String.class, staticPartnerPartyName);
        assertEquals(staticPartnerIdentifier, identifierInDb, "red_gw identifier in TB_PM_PARTY_IDENTIFIER must remain domibus-red");

        String endpointInDb = jdbcTemplate.queryForObject(
                "SELECT ENDPOINT FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", String.class, staticPartnerPartyName);
        assertEquals(initialEndpoint, endpointInDb, "red_gw endpoint in TB_PM_PARTY must remain unchanged");

        // assert valid static communication: sending a message to domibus-red still matches and succeeds
        final UserMessage validMessage = messageTestUtility.createSampleDefaultUserMessage();
        validMessage.getPartyInfo().getTo().getToPartyId().setValue(staticPartnerIdentifier);
        validMessage.getPartyInfo().getFrom().getFromPartyId().setValue(selfParty);
        validMessage.setMessageId("validPartnerMessage" + System.currentTimeMillis());
        assertNotNull(pmodeProvider.findUserMessageExchangeContext(validMessage, MSHRole.SENDING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO),
                "Subsequent message to static partner party red_gw must succeed because static configuration was preserved");

        // assert retention job protection: dynamic party cleanup must NOT delete red_gw
        partyService.removeDynamicPartiesOlderThan(new Date(System.currentTimeMillis() + 86400000L));
        Party redGwAfterRetention = pmodeProvider.findAllParties().stream().filter(p -> p.getName().equals(staticPartnerPartyName)).findFirst().orElse(null);
        assertNotNull(redGwAfterRetention, "Static partner party red_gw must NOT be removed by dynamic party retention cleanup");
        assertFalse(redGwAfterRetention.isDynamic(), "red_gw must remain static after retention cleanup");
    }

    @Test
    public void testDynamicDiscoveryUpdatesExistingDynamicPartyEndpoint() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup & receive a message from a yet unknown dynamic party (yellow_gw)
        setupPmodeWithDynamicInitiatorProcess();
        final String partyIdentifier = "yellow_gw";
        final String dynamicPartyName = expectedDynamicPartyName(partyIdentifier);
        simulateReceivingPushMessageFromDynamicParty(partyIdentifier);

        // verify yellow_gw was dynamically created with default placeholder endpoint
        Party yellowGwInitial = pmodeProvider.findAllParties().stream().filter(p -> p.getName().equals(dynamicPartyName)).findFirst().orElse(null);
        assertNotNull(yellowGwInitial, "Dynamic party yellow_gw should exist after discovery");
        assertTrue(yellowGwInitial.isDynamic(), "yellow_gw should initially be marked dynamic");
        assertEquals("msh_endpoint", yellowGwInitial.getEndpoint(), "Initial endpoint should be msh_endpoint");

        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        Boolean isDynamicInDb = jdbcTemplate.queryForObject(
                "SELECT IS_DYNAMIC FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", Boolean.class, dynamicPartyName);
        assertTrue(Boolean.TRUE.equals(isDynamicInDb), "yellow_gw in TB_PM_PARTY must have IS_DYNAMIC = true");

        String endpointInDbInitial = jdbcTemplate.queryForObject(
                "SELECT ENDPOINT FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", String.class, dynamicPartyName);
        assertEquals("msh_endpoint", endpointInDbInitial);

        // act - rediscovery / update of the existing dynamic party with a new endpoint
        final String updatedEndpoint = "http://localhost:9999/domibus/services/msh_updated";
        final String dynamicPartyType = yellowGwInitial.getIdentifiers().get(0).getPartyIdType().getValue();
        Party yellowGwUpdated = createOrUpdateParty(partyIdentifier, dynamicPartyType, updatedEndpoint, null);
        assertSame(yellowGwInitial, yellowGwUpdated);
        persistAndSignal(yellowGwUpdated);

        // assert in-memory: yellow_gw must remain dynamic and have its endpoint updated
        Party yellowGwAfter = pmodeProvider.findAllParties().stream().filter(p -> p.getName().equals(dynamicPartyName)).findFirst().orElse(null);
        assertNotNull(yellowGwAfter, "Dynamic party yellow_gw should still exist in pmode");
        assertTrue(yellowGwAfter.isDynamic(), "yellow_gw must remain dynamic");
        assertEquals(updatedEndpoint, yellowGwAfter.getEndpoint(), "yellow_gw endpoint in memory should be updated to the new endpoint");

        // assert database: yellow_gw in TB_PM_PARTY must remain IS_DYNAMIC = true and have the new endpoint
        Boolean isDynamicInDbAfter = jdbcTemplate.queryForObject(
                "SELECT IS_DYNAMIC FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", Boolean.class, dynamicPartyName);
        assertTrue(Boolean.TRUE.equals(isDynamicInDbAfter), "yellow_gw in TB_PM_PARTY must remain IS_DYNAMIC = true");

        String endpointInDbAfter = jdbcTemplate.queryForObject(
                "SELECT ENDPOINT FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", String.class, dynamicPartyName);
        assertEquals(updatedEndpoint, endpointInDbAfter, "yellow_gw endpoint in TB_PM_PARTY must be updated to the new endpoint");
    }

    @Test
    public void testUpdatingPmodeWhenDynamicPartyExists() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup & receive a message from a yet unknown dynamic party (yellow_gw)
        String pmodeXml = setupPmodeWithDynamicInitiatorProcess();
        final String partyIdentifier = "yellow_gw";
        final String dynamicPartyName = expectedDynamicPartyName(partyIdentifier);
        simulateReceivingPushMessageFromDynamicParty(partyIdentifier);

        // act - update the pmode with an inconsequential change
        uploadPMode(pmodeXml.replace("</parties>", "</parties>" + "<!-- this is an inconsequential change -->"));

        // assert - the dynamic party should still be present
        List<PartyResponseRo> allParties = partyResource.listParties(new PartyFilterRequestRO());
        assertEquals(3, allParties.size(), "3 parties should be present in pmode after update");
        assertTrue(allParties.stream().anyMatch(p -> p.isDynamic() && p.getName().equals(dynamicPartyName)), "Generated dynamic party should survive reload");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("blue_gw")), "blue_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("red_gw")), "red_gw static party should be present");
    }

    @Test
    public void testAddingStaticPartyToPmodeWhenItExistsAsDynamic() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup & receive a message from a yet unknown dynamic party (yellow_gw)
        String pmodeXml = setupPmodeWithDynamicInitiatorProcess();
        final String dynamicPartyName = "yellow_gw";
        simulateReceivingPushMessageFromDynamicParty(dynamicPartyName);

        // act - update the pmode with a new static party yellow_gw (with the same name and identifier as the dynamic one)
        String staticPartyToAdd = """
                <party name="yellow_gw" endpoint="http://localhost:8989/domibus/services/msh" allowChunking="false">
                    <identifier partyId="yellow_gw" partyIdType="partyTypeUrn"/>
                </party>""";
        uploadPMode(pmodeXml.replace("</parties>", staticPartyToAdd + "</parties>"));

        // assert - check that the static party replaced the dynamic one
        List<PartyResponseRo> allParties = partyResource.listParties(new PartyFilterRequestRO());
        assertEquals(3, allParties.size(), "3 parties should be present in pmode after update");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("yellow_gw")), "yellow_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("blue_gw")), "blue_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("red_gw")), "red_gw static party should be present");
    }

    @Test
    public void testAddingStaticPartyWhenOnlyItsNameMatchesDynamicIdentifier() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup & receive a message from a yet unknown dynamic party (yellow_gw)
        String pmodeXml = setupPmodeWithDynamicInitiatorProcess();
        final String dynamicPartyName = "yellow_gw";
        simulateReceivingPushMessageFromDynamicParty(dynamicPartyName);

        // The new static name matches only the dynamic protocol identifier, not its generated internal name.
        String staticPartyToAdd = """
                <party name="yellow_gw" endpoint="http://localhost:8989/domibus/services/msh" allowChunking="false">
                    <identifier partyId="domibus-yellow" partyIdType="partyTypeUrn"/>
                </party>""";
        uploadPMode(pmodeXml.replace("</parties>", staticPartyToAdd + "</parties>"));

        // Both distinct identities must survive under their different internal names.
        List<PartyResponseRo> allParties = partyResource.listParties(new PartyFilterRequestRO());
        assertEquals(4, allParties.size(), "The new static party must coexist with the generated dynamic party");
        assertTrue(allParties.stream().anyMatch(p -> p.isDynamic() && p.getName().equals(expectedDynamicPartyName(dynamicPartyName))));
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("yellow_gw")), "yellow_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("blue_gw")), "blue_gw static party should be present");
        assertTrue(allParties.stream().anyMatch(p -> !p.isDynamic() && p.getName().equals("red_gw")), "red_gw static party should be present");
    }

    @Test
    public void staticPartyDoesNotInheritPersistedDynamicAssociationsOnPmodeReload() throws XmlProcessingException, IOException, EbMS3Exception {
        final String pmodeXml = setupPmodeWithDynamicInitiatorProcess();
        final String partyIdentifier = "yellow_gw";
        final String staticPartyName = "yellow_static_gw";
        final Logger daoLogger = (Logger) LoggerFactory.getLogger(DynamicPartyDao.class);
        final ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        daoLogger.addAppender(appender);
        try {
            simulateReceivingPushMessageFromDynamicParty(partyIdentifier);
            final var dynamicProcess = pmodeProvider.findAllProcesses().stream()
                    .filter(process -> "tc1DynamicProcess".equals(process.getName())).findFirst().orElseThrow();
            assertTrue(dynamicProcess.getInitiatorParties().stream()
                    .anyMatch(party -> expectedDynamicPartyName(partyIdentifier).equals(party.getName())),
                    "The incoming flow must associate the dynamic sender before reload");

            // The uploaded PMode declares the same PartyId/type as static under a different name,
            // but deliberately does not associate that static party with tc1DynamicProcess.
            final String staticPartyToAdd = """
                    <party name="yellow_static_gw" endpoint="http://localhost:8989/domibus/services/msh" allowChunking="false">
                        <identifier partyId="yellow_gw" partyIdType="partyTypeUrn"/>
                    </party>""";
            uploadPMode(pmodeXml.replace("</parties>", staticPartyToAdd + "</parties>"));

            final Party staticParty = pmodeProvider.findAllParties().stream()
                    .filter(party -> staticPartyName.equals(party.getName())).findFirst().orElseThrow();
            assertFalse(staticParty.isDynamic());
            assertEquals(partyIdentifier, staticParty.getIdentifiers().get(0).getPartyId());
            assertEquals("http://localhost:8989/domibus/services/msh", staticParty.getEndpoint());
            final var reloadedProcess = pmodeProvider.findAllProcesses().stream()
                    .filter(process -> "tc1DynamicProcess".equals(process.getName())).findFirst().orElseThrow();
            assertTrue(reloadedProcess.getInitiatorParties().isEmpty(),
                    "Reload must preserve the uploaded process: the static party must not inherit the dynamic sender's association");
            assertFalse(appender.list.stream().anyMatch(event -> event.getFormattedMessage().contains(
                            "collides with a statically configured party")),
                    "Preserving the static party on reload must not attempt a dynamic update and report a false collision");
        } finally {
            daoLogger.detachAppender(appender);
            appender.stop();
            setupPmodeWithDynamicInitiatorProcess();
        }
    }

    @Test
    public void testUpdatingPModeWhenDynamicPartyExistsInDatabaseButNotInMemory() throws XmlProcessingException, IOException, EbMS3Exception {
        // arrange - pmode setup - default pmode with an additional process with blue_gw as responder party
        String pmodeXml = setupPmodeWithDynamicInitiatorProcess();

        // create a dynamic party in the database that is not present in the in-memory pmode parties
        final String dynamicPartyName = "yellow_gw";
        final String dynamicPartyTypeName = "partyType" + System.currentTimeMillis(); // use a unique party type, it must not exist in the in-memory pmode
        final String dynamicPartyTypeValue = "urn:oasis:names:tc:ebcore:partyid-type:" + dynamicPartyTypeName;
        insertDynamicPartyDirectlyInDatabase(dynamicPartyName, dynamicPartyTypeName, dynamicPartyTypeValue);

        // act - trigger a pmode update so dynamic parties from DB are reloaded in memory
        uploadPMode(pmodeXml.replace("</parties>", "</parties>" + "<!-- this is an inconsequential change -->"));

        // assert - yellow_gw dynamic party should be present in the in-memory pmode after update
        List<Party> allPartiesInPmode = pmodeProvider.findAllParties();
        Party dynParty = allPartiesInPmode.stream().filter(p -> p.getName().equals(dynamicPartyName)).findFirst().orElse(null);
        assertNotNull(dynParty, "Dynamic party " + dynamicPartyName + " should be added to pmode parties");
        assertTrue(dynParty.isDynamic(), "Dynamic party should be marked as dynamic");
        assertEquals(dynamicPartyName, dynParty.getIdentifiers().get(0).getPartyId(), "Dynamic party identifier should be the same as its name");
        assertEquals(dynamicPartyTypeValue, dynParty.getIdentifiers().get(0).getPartyIdType().getValue(), "Dynamic party identifier type should be the same as the one inserted in DB");
    }

    // helper methods

    private void insertDynamicPartyDirectlyInDatabase(String dynamicPartyName, String dynamicPartyTypeName, String dynamicPartyTypeValue) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        TransactionTemplate transactionTemplate = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        transactionTemplate.executeWithoutResult(status -> {
            Long businessProcessPk = jdbcTemplate.queryForObject("SELECT FK_BUSINESSPROCESSES FROM test_domain1.TB_PM_CONFIGURATION ORDER BY ID_PK DESC LIMIT 1", Long.class);

            jdbcTemplate.update("INSERT INTO test_domain1.TB_PM_PARTY (NAME, ENDPOINT, FK_BUSINESSPROCESS, IS_DYNAMIC) VALUES (?, ?, ?, ?)",
                    dynamicPartyName, "msh_endpoint", businessProcessPk, true);
            Long partyPk = jdbcTemplate.queryForObject("SELECT MAX(ID_PK) FROM test_domain1.TB_PM_PARTY WHERE NAME = ?", Long.class, dynamicPartyName);

            jdbcTemplate.update("INSERT INTO test_domain1.TB_PM_PARTY_ID_TYPE (NAME, VALUE, FK_BUSINESSPROCESS) VALUES (?, ?, ?)",
                    dynamicPartyTypeName, dynamicPartyTypeValue, businessProcessPk);
            Long partyIdTypePk = jdbcTemplate.queryForObject("SELECT MAX(ID_PK) FROM test_domain1.TB_PM_PARTY_ID_TYPE WHERE NAME = ?", Long.class, dynamicPartyTypeName);

            if (partyPk == null || partyIdTypePk == null) {
                throw new IllegalStateException("Could not resolve IDs for inserted dynamic party records");
            }

            jdbcTemplate.update("INSERT INTO test_domain1.TB_PM_PARTY_IDENTIFIER (PARTY_ID, FK_PARTY_ID_TYPE, FK_PARTY) VALUES (?, ?, ?)",
                    dynamicPartyName, partyIdTypePk, partyPk);
        });
    }

    private String setupPmodeWithDynamicInitiatorProcess() throws IOException, EbMS3Exception {
        // first remove any dynamic parties that might be present from previous test runs to start with a clean slate
        try {
            List<PartyResponseRo> allParties = partyResource.listParties(new PartyFilterRequestRO());
            if (allParties.stream().anyMatch(p -> p.isDynamic())) {
                partyResource.updateParties(allParties.stream().filter(p -> !p.isDynamic()).toList());
            }
        } catch (Exception e) {
            // there was no pmode yet, so no parties either - ignore
        }

        // update pmode
        String defaultPmodeXml = getResourceFromClasspathAsString("dataset/pmode/PModeTemplate.xml");
        String dynamicProcessToAdd = """
                <process name="tc1DynamicProcess" agreement="" binding="push" initiatorRole="defaultSenderRole" mep="oneway" responderRole="defaultReceiverRole">
                    <responderParties>
                        <responderParty name="blue_gw"/>
                    </responderParties>
                    <legs>
                        <leg name="pushTestcase1tc1Action"/>
                    </legs>
                </process>
                """;
        String pmodeXml = defaultPmodeXml.replace("</businessProcesses>", dynamicProcessToAdd + "</businessProcesses>");
        uploadPMode(pmodeXml);

        List<Party> allPModeParties = pmodeProvider.findAllParties();
        assertEquals(2, allPModeParties.size(), "Initially only 2 parties should be present in pmode"); // sanity test

        return pmodeXml;
    }

    private String expectedDynamicPartyName(String partyIdentifier) {
        final String partyType = messageTestUtility.createSampleDefaultUserMessage().getPartyInfo().getFrom().getFromPartyId().getType();
        return dynamicPartyNameGenerator.generatePartyName(partyIdentifier, partyType);
    }

    private void simulateReceivingPushMessageFromDynamicParty(String partyIdentifier) throws XmlProcessingException, EbMS3Exception {
        final UserMessage userMessage = messageTestUtility.createSampleDefaultUserMessage();
        userMessage.getPartyInfo().getTo().getToPartyId().setValue(selfParty);
        userMessage.getPartyInfo().getFrom().getFromPartyId().setValue(partyIdentifier);
        userMessage.setMessageId("message" + System.currentTimeMillis());

        final var exchange = pmodeProvider.findUserMessageExchangeContext(userMessage, MSHRole.RECEIVING, ProcessingType.PUSH, null, DynamicDiscoveryValueSource.PARTY_TO);
        assertNotNull(exchange);
        assertEquals(expectedDynamicPartyName(partyIdentifier), exchange.getSenderParty());
        assertEquals(partyIdentifier, userMessage.getPartyInfo().getFrom().getFromPartyId().getValue());
    }

    private String getCurrentPModeXml() throws IOException, EbMS3Exception {
        try (InputStream input = adminGui.downloadPmode(adminGui.getCurrentPMode().getId(), true, true).getBody().getInputStream()) {
            return IOUtils.toString(input, StandardCharsets.UTF_8);
        }
    }

    private void uploadPMode(String pmodeXml) throws IOException, EbMS3Exception {
        MultipartFile multipartFile = new MockMultipartFile("file", "pmode.xml", "text/xml", pmodeXml.getBytes());
        adminGui.uploadPMode(multipartFile, "test description - upload pmode");
    }

    private DynamicDiscoveryPModeProvider getDynamicDiscoveryPModeProvider() {
        if (pmodeProvider instanceof MultiDomainPModeProvider multiDomainPModeProvider) {
            return (DynamicDiscoveryPModeProvider) multiDomainPModeProvider.getCurrentPModeProvider();
        }
        return (DynamicDiscoveryPModeProvider) pmodeProvider;
    }

    private Party createOrUpdateParty(String partyIdentifier, String partyType, String endpoint, String securityProfile) {
        return ReflectionTestUtils.invokeMethod(getDynamicDiscoveryPModeProvider(), "createOrUpdateParty", partyIdentifier, partyType, endpoint, securityProfile);
    }

    private void persistAndSignal(Party party) {
        ReflectionTestUtils.invokeMethod(getDynamicDiscoveryPModeProvider(), "persistAndSignal", party);
    }

}
