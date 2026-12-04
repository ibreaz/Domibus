package eu.domibus.pmode;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.security.AuthRole;
import eu.domibus.api.util.xml.UnmarshallerResult;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.ConfigurationRawDAO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.web.rest.PModeResource;
import eu.domibus.web.rest.ro.ValidationResponseRO;
import jakarta.annotation.Resource;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.Validate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;

import static org.hamcrest.CoreMatchers.allOf;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;


/**
 * This JUNIT implements the Test cases: UploadPMode - 01, UploadPMode - 02, UploadPMode - 03.
 *
 * @author martifp
 * @author Catalin Enache
 */
@SuppressWarnings("ConstantConditions")
public class UploadPModeIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(UploadPModeIT.class);

    public static final String SCHEMAS_DIR = "schemas/";
    public static final String DOMIBUS_PMODE_XSD = "domibus-pmode.xsd";

    private static final MessageExchangeConfiguration BLUE_2_RED_SERVICE1_ACTION1
        = new MessageExchangeConfiguration("agreement1110", "blue_gw", "red_gw",
            "testService1", "tc1Action", "pushTestcase1tc1Action");


    private static final String PREFIX_MPC_URI = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    public static final String SAMPLE_PMODES_DOMIBUS_CONFIGURATION_VALID_XML = "samplePModes/domibus-configuration-valid.xml";


    @Autowired
    PModeResource adminGui;

    @Autowired
    ConfigurationDAO configurationDAO;

    @Autowired()
    @Qualifier("jaxbContextConfig")
    @Resource(name = "jaxbContextConfig")
    private JAXBContext jaxbContext;

    @Autowired
    XMLUtil xmlUtil;

    @Autowired
    ConfigurationRawDAO configurationRawDAO;

    private Locale defaultLocale;
    private final Map<String, String> originalSecurityProfileProperties = new LinkedHashMap<>();

    @BeforeEach
    public void setUp() {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        "domibus",
                        "domibus",
                        Collections.singleton(new SimpleGrantedAuthority(AuthRole.ROLE_ADMIN.name()))));
        deleteCurrentPMode();
        originalSecurityProfileProperties.put("domibus.security.profile.rsa_ski.enabled",
                domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.enabled"));
        originalSecurityProfileProperties.put("domibus.security.profile.rsa_bst.enabled",
                domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled"));
        originalSecurityProfileProperties.put(DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE,
                domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE));
    }

    @AfterEach
    public void tearDown() {
        if (defaultLocale != null) {
            Locale.setDefault(defaultLocale);
        }
        setAuth();
        originalSecurityProfileProperties.forEach(domibusPropertyProvider::setProperty);
        deleteCurrentPMode();
    }

    /**
     * Tests that the PMODE is correctly saved in the DB.
     */
    @Test
    public void testSavePModeOk() throws Exception {
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/domibus-configuration-valid.xml");
        pModeProvider.updatePModes(IOUtils.toByteArray(is), "description");
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a wrong configuration.
     */
    @Test
    public void testSavePModeNOk() throws IOException {
        String pmodeName = "domibus-configuration-xsd-not-compliant.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);

        MultipartFile pModeContent = new MockMultipartFile("wrong-domibus-configuration", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail();
        } catch (PModeValidationException ex) {
            assertTrue(ex.getMessage().contains("Failed to upload the PMode file due to"));
        }
    }

    private Configuration testUpdatePModes(final byte[] bytes) throws JAXBException {
        final Configuration configuration = (Configuration) this.jaxbContext.createUnmarshaller().unmarshal(new ByteArrayInputStream(bytes));
        configurationDAO.updateConfiguration(configuration);
        return configuration;
    }

    /**
     * Tests that a subset of the PMODE file content (given a fixed pModeKey) is correctly stored in the DB.
     * <p>
     * PMODE Key  = Initiator Party: Responder Party: Service name: Action name: Agreement: Test case name
     */
    @Test
    public void testVerifyPModeContent() throws IOException, JAXBException, SQLException, EbMS3Exception {
//        Server.createWebServer("-web", "-webAllowOthers", "-webPort", "8082").start();

        InputStream is = getClass().getClassLoader().getResourceAsStream(SAMPLE_PMODES_DOMIBUS_CONFIGURATION_VALID_XML);
        Configuration configuration = testUpdatePModes(IOUtils.toByteArray(is));
        pModeProvider.refresh();

        // Starts to check that the content of the XML file has actually been saved!
        Party receiverParty = pModeProvider.getPartyByName(BLUE_2_RED_SERVICE1_ACTION1.getReceiverParty());
        Validate.notNull(receiverParty, "Responder party was not found");
        Party senderParty = pModeProvider.getPartyByName(BLUE_2_RED_SERVICE1_ACTION1.getSenderParty());
        Validate.notNull(senderParty, "Initiator party was not found");
        List<String> parties = new ArrayList<>();
        parties.add(receiverParty.getName());
        parties.add(senderParty.getName());

        boolean partyFound = false;
        Iterator<Party> partyIterator = configuration.getBusinessProcesses().getParties().iterator();
        while (!partyFound && partyIterator.hasNext()) {
            Party party = partyIterator.next();
            partyFound = parties.contains(party.getName());
        }
        assertTrue(partyFound);

        String savedActionName = BLUE_2_RED_SERVICE1_ACTION1.getAction();
        boolean actionFound = false;
        Iterator<Action> actionIterator = configuration.getBusinessProcesses().getActions().iterator();
        while (!actionFound && actionIterator.hasNext()) {
            Action action = actionIterator.next();
            if (action.getName().equals(savedActionName)) {
                actionFound = true;
            }
        }
        assertTrue(actionFound);

        String savedServiceName = BLUE_2_RED_SERVICE1_ACTION1.getService();
        boolean serviceFound = false;
        Iterator<Service> serviceIterator = configuration.getBusinessProcesses().getServices().iterator();
        while (!serviceFound && serviceIterator.hasNext()) {
            Service service = serviceIterator.next();
            if (service.getName().equals(savedServiceName)) {
                serviceFound = true;
            }
        }
        assertTrue(serviceFound);

        LegConfiguration savedLegConf = pModeProvider.getLegConfigurationByName(BLUE_2_RED_SERVICE1_ACTION1.getLeg());
        boolean legConfFound = false;
        Iterator<LegConfiguration> legConfIterator = configuration.getBusinessProcesses().getLegConfigurations().iterator();
        while (!legConfFound && legConfIterator.hasNext()) {
            LegConfiguration legConf = legConfIterator.next();
            if (legConf.getName().equals(savedLegConf.getName())) {
                legConfFound = true;
            }
        }
        assertTrue(legConfFound);

        String savedAgreementName = BLUE_2_RED_SERVICE1_ACTION1.getAgreementName();
        boolean agreementFound = false;
        Iterator<Agreement> agreementIterator = configuration.getBusinessProcesses().getAgreements().iterator();
        while (!agreementFound && agreementIterator.hasNext()) {
            Agreement agreement = agreementIterator.next();
            if (agreement.getName().equals(savedAgreementName)) {
                agreementFound = true;
            }
        }
        assertTrue(agreementFound);

        List<String> mpcUriList = pModeProvider.getMpcURIList();
        Map<String, Mpc> savedMpcs = new HashMap<>();
        for (String mpcUri : mpcUriList) {
            String mpcName = mpcUri.substring(PREFIX_MPC_URI.length());
            savedMpcs.put(mpcName, pModeProvider.getMpcByName(mpcName));
        }

        for (Mpc mpc : configuration.getMpcs()) {
            Mpc savedMpc = savedMpcs.get(mpc.getName());
            assertNotNull(savedMpc);
            assertEquals(mpc.getName(), savedMpc.getName());
            assertEquals(mpc.getQualifiedName(), savedMpc.getQualifiedName());
            assertEquals(mpc.getRetentionDownloaded(), savedMpc.getRetentionDownloaded());
            assertEquals(mpc.getRetentionUndownloaded(), savedMpc.getRetentionUndownloaded());
        }
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a validation error (maxLength exceeded).
     */
    @Test
    public void testSavePModeValidationError() throws IOException {
        String pmodeName = "domibus-configuration-long-names.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-configuration-long-names", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail();
        } catch (PModeValidationException ex) {
            assertEquals(2, ex.getIssues().size());
            assertTrue(ex.getIssues().get(0).getMessage().contains("is not facet-valid with respect to maxLength"));
        }
    }

    @Test
    public void testCheckLegsWithSplittingConfiguration() throws IOException {
        String pmodeName = "domibus-configuration-splitting-valid.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile(pmodeName, pmodeName, "text/xml", IOUtils.toByteArray(is));

        try {
            adminGui.uploadPMode(pModeContent, "description");
        } catch (Exception e) {
            LOG.error("Failed to upload Pmode", e);
            fail("Uploading Pmode failed");
        }

        final boolean hasLegWithSplittingConfiguration = pModeProvider.hasLegWithSplittingConfiguration();
        assertTrue(hasLegWithSplittingConfiguration);
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a validation error (maxSize overflow value).
     */
    @Test
    public void testSavePModeValidationError_MaxSize_Overflow() throws IOException {
        String pmodeName = "domibus-configuration-maxsize-overflow.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-configuration-maxsize-overflow", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertEquals(0, ex.getIssues().size());
            assertTrue(ex.getMessage().contains("[DOM_003]:Failed to upload the PMode file due to: NumberFormatException: For input string: \"40894464534632746754875696\""));
        }
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a validation error (two regex in payloadProfile).
     */
    @Test
    public void testSavePModeValidationError_TwoRegexInPayloadProfile() throws IOException {
        String pmodeName = "domibus-configuration-two-regex-in-payloadProfile.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-configuration-two-regex-in-payloadProfile", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertEquals(2, ex.getIssues().size());
            assertTrue(ex.getIssues().get(0).getMessage().contains("Only one payload is allowed with regex value in the cid AND/OR mimeType."));
            assertTrue(ex.getIssues().get(1).getMessage().contains("Only one payload is allowed with regex value in the cid AND/OR mimeType."));
        }
    }


    /**
     * Tests that a PMODE can be serialized/deserialized properly.
     */
    @Test
    public void testVerifyPartyListUpdate() throws Exception {
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/domibus-configuration-valid.xml");
        byte[] bytes = IOUtils.toByteArray(is);

        InputStream xsdStream = getClass().getClassLoader().getResourceAsStream(SCHEMAS_DIR + DOMIBUS_PMODE_XSD);
        ByteArrayInputStream xmlStream = new ByteArrayInputStream(bytes);

        UnmarshallerResult unmarshallerResult = xmlUtil.unmarshal(true, jaxbContext, xmlStream, xsdStream);
        Configuration configuration = unmarshallerResult.getResult();

        pModeProvider.serializePModeConfiguration(configuration);
    }


    /**
     * Tests that the PMode is not saved in the DB because there is a validation error for duplicate party identifier.
     */
    @Test
    public void testUploadPmodeDuplicateIdentifier() throws IOException {
        String pmodeName = "domibus-pmode-identifier-validation-blue.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-pmode-identifier-validation-blue", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertTrue(ex.getIssues().get(1).getMessage().contains("Duplicate party identifier [domibus-blue] found"));
            assertTrue(ex.getIssues().get(2).getMessage().contains("Duplicate party identifier [domibus-red] found"));
        }
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a validation error for duplicate entities.
     */
    @Test
    public void testUploadPmodeDuplicateEntities() throws IOException {
        String pmodeName = "domibus-pmode-duplicate-entities-validation-blue.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-pmode-duplicate-entities-validation-blue", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertTrue(ex.getIssues().get(1).getMessage().contains("Duplicate unique value [http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC]"));
            assertThat(ex.getIssues().get(2).getMessage(), allOf(containsString("[defaultSenderRole] declared for identity constraint"), containsString("of element \"roles\"")));
            assertTrue(ex.getIssues().get(3).getMessage().contains("Duplicate unique value [partyTypeUrn]"));
            assertTrue(ex.getIssues().get(4).getMessage().contains("Duplicate unique value [urn:oasis:names:tc:ebcore:partyid-type:unregistered]"));
            assertTrue(ex.getIssues().get(5).getMessage().contains("Duplicate unique value [red_gw]"));
            assertTrue(ex.getIssues().get(6).getMessage().contains("Duplicate unique value [oneway]"));
        }
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a type validation error for AS entities.
     */
    @Test
    public void testUploadPmodeAs4BooleanEntities() throws IOException {
        String pmodeName = "domibus-pmode-AS4-entities-validation-blue.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-pmode-AS4-entities-validation-blue", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertEquals(4, ex.getIssues().size());
            assertTrue(ex.getIssues().get(0).getMessage().contains("'true123' is not a valid value for 'boolean'."));
            assertTrue(ex.getIssues().get(1).getMessage().contains("The value 'true123' of attribute 'duplicateDetection' on element 'receptionAwareness' is not valid with respect to its type, 'boolean'."));
            assertTrue(ex.getIssues().get(2).getMessage().contains(" 'true11' is not a valid value for 'boolean'."));
            assertTrue(ex.getIssues().get(3).getMessage().contains("The value 'true11' of attribute 'nonRepudiation' on element 'reliability' is not valid with respect to its type, 'boolean'."));
        }
    }

    /**
     * Tests that the PMode is not saved in the DB because there is a validation error for URI attributes exceeds-maxlength.
     */
    @Test
    public void testUploadPmode_URI_attributes_Exceeds_MaxLength() throws IOException {
        String pmodeName = "domibus-pmode-URI-attributes-exceeds-maxlength.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-pmode-URI-attributes-exceeds-maxlength", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            adminGui.uploadPMode(pModeContent, "description");
            fail("exception expected");
        } catch (PModeValidationException ex) {
            assertEquals(4, ex.getIssues().size());
            assertTrue(ex.getIssues().get(0).getMessage().contains("is not facet-valid with respect to maxLength '1024' for type 'max1024-anyURI"));
            assertTrue(ex.getIssues().get(1).getMessage().contains("attribute 'value' on element 'partyIdType' is not valid with respect to its type, 'max1024-anyURI"));
            assertTrue(ex.getIssues().get(2).getMessage().contains("is not facet-valid with respect to maxLength '1024' for type 'max1024-anyURI"));
            assertTrue(ex.getIssues().get(3).getMessage().contains("attribute 'endpoint' on element 'party' is not valid with respect to its type, 'max1024-anyURI"));
        }
    }

    /**
     * Tests that the PMode uploaded successfully without payload profile.
     */
    @Test
    public void testUploadPmode_WithOut_PayloadProfile() throws IOException {
        String pmodeName = "domibus-pmode-without_payloadprofile.xml";
        InputStream is = getClass().getClassLoader().getResourceAsStream("samplePModes/" + pmodeName);
        MultipartFile pModeContent = new MockMultipartFile("domibus-pmode-without_payloadprofile", pmodeName, "text/xml", IOUtils.toByteArray(is));
        try {
            ValidationResponseRO response = adminGui.uploadPMode(pModeContent, "description");
            assertEquals("PMode file has been successfully uploaded.", response.getMessage());
        } catch (PModeValidationException ex) {
            assertEquals(0, ex.getIssues().size());

        }
    }

    @Test
    public void testUploadPModeWithUnknownPartySecurityProfileReturnsWarning() throws Exception {
        enableSecurityProfiles();

        List<ValidationIssue> issues = uploadPModeWithSecurityProfiles("unknown_profile", "rsa_ski");

        assertSecurityProfileWarning(issues,
                "Security profile [unknown_profile] of party [red_gw] is not enabled or not found among configured security profiles.");
        assertEquals("unknown_profile", pModeProvider.getPartyByName("red_gw").getSecurityProfile());
    }

    @Test
    public void testUploadPModeWithPartySecurityProfileWhenProfilesDisabledReturnsWarning() throws Exception {
        domibusPropertyProvider.setBooleanProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE, false);

        List<ValidationIssue> issues = uploadPModeWithSecurityProfiles("rsa_bst", "rsa");

        assertSecurityProfileWarning(issues,
                "Security profile [rsa_bst] is configured on party [red_gw], but security profiles are disabled.");
        assertEquals("rsa_bst", pModeProvider.getPartyByName("red_gw").getSecurityProfile());
    }

    @Test
    public void testUploadPModeWithUnknownLegSecurityProfileReturnsWarning() throws Exception {
        enableSecurityProfiles();

        List<ValidationIssue> issues = uploadPModeWithSecurityProfiles("rsa_bst", "unknown_leg_profile");

        assertSecurityProfileWarning(issues,
                "Security profile [unknown_leg_profile] of leg configuration [pushTestcase1tc1Action] is not enabled or not found among configured security profiles.");
        assertEquals("unknown_leg_profile", pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
    }

    @Test
    public void testUploadPModeWithPartySecurityProfileAndLegacyLegSecurityReturnsWarning() throws Exception {
        enableSecurityProfiles();

        List<ValidationIssue> issues = uploadPModeWithSecurityProfiles("rsa_bst", "");

        assertSecurityProfileWarning(issues,
                "Leg configuration [pushTestcase1tc1Action] uses security [eDeliveryAS4Policy] without a security profile; the default [rsa] profile is used for sending unless overridden on the party. For receiving, this leg declares no profile for security-profile matching or validation.");
        assertEquals("rsa_bst", pModeProvider.getPartyByName("red_gw").getSecurityProfile());
        assertNull(pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
    }

    @Test
    public void testUploadPModeWithValidPartyAndLegSecurityProfilesReturnsNoWarning() throws Exception {
        enableSecurityProfiles();

        List<ValidationIssue> issues = uploadPModeWithSecurityProfiles("rsa_bst", "rsa_ski");

        assertTrue(issues.isEmpty(), "Valid party and leg profiles must not produce validation issues");
        assertEquals("rsa_bst", pModeProvider.getPartyByName("red_gw").getSecurityProfile());
        assertEquals("rsa_ski", pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action").getSecurity().getSecurityProfile());
    }

    private void enableSecurityProfiles() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_ski.enabled", true);
        domibusPropertyProvider.setBooleanProperty(currentDomain, "domibus.security.profile.rsa_bst.enabled", true);
        domibusPropertyProvider.setBooleanProperty(currentDomain, DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
    }

    private List<ValidationIssue> uploadPModeWithSecurityProfiles(String partySecurityProfile, String legSecurityProfile) throws Exception {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("dataset/pmode/PModeTemplate.xml")) {
            String xml = new String(IOUtils.toByteArray(is), StandardCharsets.UTF_8)
                    .replace("endpoint=\"http://localhost:8892/domibus/services/msh\"",
                            "endpoint=\"http://localhost:8892/domibus/services/msh\" securityProfile=\"" + partySecurityProfile + "\"")
                    .replace("profile=\"rsa\"", legSecurityProfile.isEmpty() ? "" : "profile=\"" + legSecurityProfile + "\"");
            return pModeProvider.updatePModes(xml.getBytes(StandardCharsets.UTF_8), "security profile validation");
        }
    }

    private void assertSecurityProfileWarning(List<ValidationIssue> issues, String expectedMessage) {
        assertFalse(issues.isEmpty());
        assertTrue(issues.stream().allMatch(issue -> issue.getLevel() == ValidationIssue.Level.WARNING));
        assertTrue(issues.stream().anyMatch(issue -> expectedMessage.equals(issue.getMessage())),
                "Expected warning: " + expectedMessage);
    }
}
