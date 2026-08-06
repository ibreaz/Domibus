package eu.domibus.core.message.reliability;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.monitoring.ConnectionMonitoringHelper;
import eu.domibus.core.property.DomibusPropertyResourceHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.XmlProcessingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SMART_RETRY_ENABLED;
import static org.junit.jupiter.api.Assertions.*;

public class ReliabilityServiceIT extends AbstractTomcatTestIT {

    private final static DomibusLogger LOG = DomibusLoggerFactory.getLogger(ReliabilityServiceIT.class);

    @Autowired
    private ReliabilityService reliabilityService;

    @Autowired
    private NonRepudiationService nonRepudiationService;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    SmartRetryService smartRetryService;

    @Autowired
    private PartyStatusDao partyStatusDao;

    @Autowired
    DomibusPropertyResourceHelper domibusPropertyResourceHelper;

    @BeforeEach
    public void before() throws XmlProcessingException, IOException {
        uploadPMode(18001);
    }

    @AfterEach
    void tearDown() {
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_SMART_RETRY_ENABLED, true, "");
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED, true, "");
    }

    @Test
    public void isPartyReachable() {
        String testedPartyName = "one";
        PartyStatusEntity success = createPartyStatus(testedPartyName, "SUCCESS");

        assertNotNull(partyStatusDao.findByName(testedPartyName));
        assertTrue(smartRetryService.isPartyReachable(testedPartyName));

        deleteParty(success);
    }

    @Test
    public void isPartyNotReachable() {
        String testedPartyName = "one";
        PartyStatusEntity error = createPartyStatus(testedPartyName, "ERROR");

        assertNotNull(partyStatusDao.findByName(testedPartyName));
        assertFalse(smartRetryService.isPartyReachable(testedPartyName));

        deleteParty(error);
    }

    @Test
    public void isPartyReachableFirstTime() {
        String testedPartyName = "one";

        assertNull(partyStatusDao.findByName(testedPartyName)); //does not exist
        assertTrue(smartRetryService.isPartyReachable(testedPartyName)); //assume it's reachable if status entry doesn't exist yet (optimistic retry)
    }

    @Test
    public void isSmartRetryEnabledForParty_true() {
        String testedPartyRed = "domibus-red";
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED, true, ConnectionMonitoringHelper.ALL_PARTIES);
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_SMART_RETRY_ENABLED, true, testedPartyRed);

        assertTrue(smartRetryService.isSmartRetryEnabledForParty(testedPartyRed));
    }

    @Test
    public void isSmartRetryEnabledForParty_false_NoSmartRetry() {
        String testedPartyRed = "domibus-red";
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_SMART_RETRY_ENABLED, true, "");

        assertFalse(smartRetryService.isSmartRetryEnabledForParty(testedPartyRed));
    }

    @Test
    public void isSmartRetryEnabledForLongList() {
        String testedPartyRed = "domibus-red";
        String testedPartyBlue = "domibus-blue";
        String longListOfPartiesWithDuplicates = String.join(",", testedPartyRed, testedPartyBlue,
                testedPartyRed, testedPartyBlue,
                testedPartyRed, "", "", testedPartyBlue);
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_MONITORING_CONNECTION_PARTY_ENABLED, true, ConnectionMonitoringHelper.ALL_PARTIES);
        domibusPropertyResourceHelper.setPropertyValue(DOMIBUS_SMART_RETRY_ENABLED, true, longListOfPartiesWithDuplicates);

        assertTrue(smartRetryService.isSmartRetryEnabledForParty(testedPartyRed));
        assertTrue(smartRetryService.isSmartRetryEnabledForParty(testedPartyBlue));
        assertFalse(smartRetryService.isSmartRetryEnabledForParty("random"));
    }

    @Test
    @Transactional
    public void testHandleReliabilityWithDuplicateRawEnvelope() {

        String messageId = UUID.randomUUID().toString();
        UserMessageLog userMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(messageId, new Date());
        UserMessage userMessage = userMessageLog.getUserMessage();
        String rawXml = "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\"><SOAP-ENV:Body/></SOAP-ENV:Envelope>";

        nonRepudiationService.saveUserMessageRawEnvelope(rawXml, userMessage.getEntityId());

        entityManager.flush();

        String rawXmlV2 = "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\"><SOAP-ENV:Body>Updated</SOAP-ENV:Body></SOAP-ENV:Envelope>";

        ResponseResult responseResult = new ResponseResult();
        responseResult.setResponseStatus(ResponseHandler.ResponseStatus.OK);

        ReliabilityDTO reliabilityDTO = new ReliabilityDTO(
                userMessage,
                userMessageLog,
                ReliabilityChecker.CheckResult.OK,
                rawXmlV2,
                null, // responseSoapMessage
                responseResult,
                null, // legConfiguration
                null, // attempt
                null  // throwable
        );

        // This should trigger saveUserMessageRawEnvelopeInANewTransaction again, which will fail with DataIntegrityViolationException
        // then it should call updateUserMessageRawEnvelopeInANewTransaction.
        reliabilityService.handleReliability(reliabilityDTO);

        // The message status should be ACKNOWLEDGED
        assertEquals(MessageStatus.ACKNOWLEDGED, userMessageLog.getMessageStatus());

        // Verify it is indeed updated in the database
        entityManager.flush();
        entityManager.clear();
        UserMessageLog updatedLog = entityManager.find(UserMessageLog.class, userMessageLog.getEntityId());
        assertEquals(MessageStatus.ACKNOWLEDGED, updatedLog.getMessageStatus());

        String savedRawXml = nonRepudiationService.getUserMessageEnvelope(messageId, userMessage.getMshRole().getRole());
        assertEquals(rawXmlV2, savedRawXml);
    }

    private PartyStatusEntity createPartyStatus(String partyName, String status) {
        PartyStatusEntity partyStatusEntity = new PartyStatusEntity();
        partyStatusEntity.setPartyName(partyName);
        partyStatusEntity.setConnectivityStatus(status);
        partyStatusDao.create(partyStatusEntity);

        return partyStatusEntity;
    }

    private void deleteParty(PartyStatusEntity party){
        partyStatusDao.delete(party);
    }

}
