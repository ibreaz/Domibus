package eu.domibus.plugin.ws.webservice;


import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.retention.MessageRetentionDefaultService;
import eu.domibus.core.pmode.multitenancy.MultiDomainPModeProvider;
import eu.domibus.messaging.XmlProcessingException;
import eu.domibus.plugin.ws.AbstractWSPluginTestIT;
import eu.domibus.plugin.ws.generated.SubmitMessageFault;
import eu.domibus.plugin.ws.generated.body.SubmitRequest;
import eu.domibus.plugin.ws.generated.body.SubmitResponse;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging;
import eu.domibus.test.common.SoapSampleUtil;
import mockit.Expectations;
import mockit.Injectable;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static eu.domibus.core.payload.persistence.filesystem.PayloadFileStorage.ATTACHMENT_STORAGE_LOCATION;
import static org.junit.jupiter.api.Assertions.*;

/**
 *
 * @author Breaz Ionut
 * @since 5.2
 */

class SubmitMessageWithHashIT extends AbstractWSPluginTestIT {

    @Autowired
    MessageRetentionDefaultService messageRetentionDefaultService;

    @Autowired
    UserMessageService userMessageService;

    @Autowired
    SoapSampleUtil soapSampleUtil;

    @Autowired
    ErrorLogService errorLogService;

    @Autowired
    MSHDispatcher mshDispatcher;

    @Autowired
    MultiDomainPModeProvider pModeProvider;

    @Autowired
    ReliabilityChecker reliabilityChecker;

    @Injectable
    private DomibusPropertyProvider domibusPropertyProvider;

    @TempDir
    Path tempDir;

    @BeforeEach
    public void before(WireMockRuntimeInfo wmRuntimeInfo) throws IOException, XmlProcessingException {
        uploadPmode(wmRuntimeInfo.getHttpPort());
    }

    @Test
    void submitMessageWithInvalidHashPayloadInDB() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref, "1234");
        Messaging ebMSHeaderInfo = createMessageHeaderWs(payloadHref);

        //we save the JMS manager to restore it later
        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        super.prepareSendMessage("validAS4Response.xml", Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"), Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));

        SubmitMessageFault submitMessageFault = assertThrows(SubmitMessageFault.class, () -> {
            SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);
        });
        assertEquals("Message submission failed", submitMessageFault.getMessage());
        // TODO IB !!!! maybe it's not good that we do this check at save and we get a decompression error
        assertEquals("EBMS:0303", submitMessageFault.getFaultInfo().getCode());
        assertTrue(submitMessageFault.getFaultInfo().getMessage().contains("Computed content hash (SHA-256) does not correspond with the received contentHash"));
        itTestsService.setJmsManager(savedJmsManagerField);
        // TODO IB !!!! this might leave a message that could affect other ITs
        // TODO IB !!!! what should we do with the message that was saved but has invalid hash? Should be marked as Failed
        //      userMessageLog.getMessageStatus() should be MessageStatus.SEND_FAILURE
        // TODO IB !!!! deleteAllMessages(messageID.get(0));
    }

    @Test
    void submitMessageWithValidHashPayloadInDB() throws Exception {
        submitMessageWithValidHash();
    }

    @Test
    void submitMessageWithValidHashPayloadInFileSystem() throws Exception {

        final File temporaryDirectoryLocation = tempDir.toFile();
        new Expectations() {{
            domibusPropertyProvider.getProperty(ATTACHMENT_STORAGE_LOCATION);
            result = temporaryDirectoryLocation.getAbsolutePath();
        }};

        try {

            submitMessageWithValidHash();
        }
        finally {

        }
    }


    private void submitMessageWithValidHash() throws Exception {
        String payloadHref = "cid:message";
        SubmitRequest submitRequest = createSubmitRequestWs(payloadHref, "2a31856e015ef9ae2d7d3106bb6a3e12d3d11e648d9bcdc29a5b5eddb62c4feb");
        Messaging ebMSHeaderInfo = createMessageHeaderWs(payloadHref);

        //we save the JMS manager to restore it later
        Object savedJmsManagerField = itTestsService.prepareMocksForSendingMessage("validAS4Response.xml", "123", ReliabilityChecker.CheckResult.OK);

        super.prepareSendMessage("validAS4Response.xml", Pair.of("MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"), Pair.of("REF_MESSAGE_ID", UUID.randomUUID() + "@domibus.eu"));
        SubmitResponse response = webServicePluginInterface.submitMessage(submitRequest, ebMSHeaderInfo);

        //put the real manager back
        itTestsService.setJmsManager(savedJmsManagerField);

        final List<String> messageID = response.getMessageID();
        assertNotNull(response);
        assertNotNull(messageID);
        assertEquals(1, messageID.size());
        final String messageId = messageID.iterator().next();

        final List<Long> messageEntityID = response.getMessageEntityID();
        assertNotNull(messageEntityID);
        assertEquals(1, messageEntityID.size());

        domibusConditionUtil.waitUntilMessageIsAcknowledged(messageId);

        deleteAllMessages(messageID.get(0));
    }



    //TODO IB !!!! test with storage on disk

    //TODO IB !!!! test with storage on file system

    //TODO IB !!!! test by changing the message on disk

    //TODO IB !!!! test by changing the message in DB
}
