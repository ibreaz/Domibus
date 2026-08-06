package eu.domibus.core.message.reliability;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.RawEnvelopeDto;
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
import eu.domibus.core.ebms3.sender.retry.SmartRetryService;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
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
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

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

    @Autowired
    private UserMessageLogDao userMessageLogDao;

    @Autowired
    private UserMessageRawEnvelopeDao rawEnvelopeLogDao;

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
    public void testHandleReliabilityWithDuplicateRawEnvelope_RequiresNew() throws Exception {
        String messageId = UUID.randomUUID().toString();

        // Step 1: Create a message and save its raw envelope.
        // We do this outside the main test transaction to ensure they are committed.
        final UserMessageLog[] userMessageLogArr = new UserMessageLog[1];
        executeInTransaction(() -> {
            userMessageLogArr[0] = messageDaoTestUtil.createUserMessageAndUserMessageLog(messageId, new Date());
            UserMessage userMessageInside = userMessageLogArr[0].getUserMessage();
            String rawXml = "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\"><SOAP-ENV:Body/></SOAP-ENV:Envelope>";

            nonRepudiationService.saveUserMessageRawEnvelope(rawXml, userMessageInside.getEntityId());

            entityManager.flush();
        });
        UserMessageLog userMessageLog = userMessageLogArr[0];
        UserMessage userMessage = userMessageLog.getUserMessage();

        String rawXmlV2 = "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\"><SOAP-ENV:Body>Updated</SOAP-ENV:Body></SOAP-ENV:Envelope>";
        byte[] rawXmlV2Bytes = rawXmlV2.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream byteStream = new ByteArrayOutputStream(rawXmlV2Bytes.length);
        try (GZIPOutputStream zipStream = new GZIPOutputStream(byteStream)) {
            zipStream.write(rawXmlV2Bytes);
        }
        byte[] gzippedRawXmlV2 = byteStream.toByteArray();

        ResponseResult responseResult = new ResponseResult();
        responseResult.setResponseStatus(ResponseHandler.ResponseStatus.OK);
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        Ebms3SignalMessage ebms3SignalMessage = new Ebms3SignalMessage();
        Ebms3MessageInfo ebms3MessageInfo = new Ebms3MessageInfo();
        ebms3MessageInfo.setMessageId(UUID.randomUUID().toString());
        ebms3SignalMessage.setMessageInfo(ebms3MessageInfo);
        ebms3Messaging.setSignalMessage(ebms3SignalMessage);
        responseResult.setResponseMessaging(ebms3Messaging);

        SOAPMessage responseSoapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_1_PROTOCOL).createMessage();

        ReliabilityDTO reliabilityDTO = new ReliabilityDTO(
                userMessage,
                userMessageLog,
                ReliabilityChecker.CheckResult.OK,
                gzippedRawXmlV2,
                true,
                responseSoapMessage, // responseSoapMessage
                responseResult,
                null, // legConfiguration
                null, // attempt
                null  // throwable
        );

        // Step 2: Call handleReliability.
        // This should trigger saveUserMessageRawEnvelopeInANewTransaction again, which will fail with DataIntegrityViolationException
        // then it should call updateUserMessageRawEnvelopeInANewTransaction.
        reliabilityService.handleReliability(reliabilityDTO);

        // Step 3: Verify the results.
        // The message status should be ACKNOWLEDGED.
        UserMessageLog updatedLog = userMessageLogDao.findByEntityId(userMessageLog.getEntityId());
        assertEquals(MessageStatus.ACKNOWLEDGED, updatedLog.getMessageStatus());

        // The raw envelope should be updated with the new XML content.
        RawEnvelopeDto rawEnvelopeDto = rawEnvelopeLogDao.findUserMessageEnvelopeById(userMessage.getEntityId());
        assertNotNull(rawEnvelopeDto);
        assertTrue(rawEnvelopeDto.isCompressed());
        String savedRawXml = rawEnvelopeDto.getRawXmlMessage();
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
