package eu.domibus.core.message;

import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.sender.retry.UpdateRetryLoggingService;
import eu.domibus.core.message.compression.CompressionService;
import eu.domibus.core.message.splitandjoin.SplitAndJoinService;
import eu.domibus.core.payload.persistence.DomibusPayloadManagerSpiProviderImpl;
import eu.domibus.core.payload.persistence.PayloadPersistence;
import eu.domibus.core.plugin.notification.BackendNotificationService;
import eu.domibus.core.plugin.transformer.SubmissionAS4Transformer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static eu.domibus.common.model.configuration.Payload_.MIME_TYPE;
import static eu.domibus.core.message.MessagingServiceImpl.MIME_TYPE_APPLICATION_UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ioana Dragusanu
 * @author Cosmin Baciu
 * @since 3.3
 */

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class MessagingServiceImplTest {

    @InjectMocks
    MessagingServiceImpl messagingService;

    @Mock
    DomibusPayloadManagerSpiProviderImpl domibusPayloadManagerSpiProvider;

    @Mock
    UserMessagePayloadService userMessagePayloadService;

    @Mock
    PayloadPersistence payloadPersistence;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    LegConfiguration legConfiguration;

    @Mock
    SplitAndJoinService splitAndJoinService;

    @Mock
    CompressionService compressionService;

    @Mock
    DomibusTaskExecutor domainTaskExecutor;

    @Mock
    UserMessageService userMessageService;

    @Mock
    BackendNotificationService backendNotificationService;

    @Mock
    UserMessageLogDao userMessageLogDao;

    @Mock
    PartInfoServiceImpl partInfoService;

    @Mock
    UserMessageDao userMessageDao;

    @Mock
    SubmissionAS4Transformer transformer;

    @Mock
    UpdateRetryLoggingService updateRetryLoggingService;

    @Test
    void testStoreMessageCalls(@Mock final UserMessage userMessage) {
        messagingService.storeMessagePayloads(userMessage, null, MSHRole.SENDING, legConfiguration, "backend");
    }

    @Test
    void setContentType_unknown(@Mock PartInfo partInfo, @Mock DataHandler dataHandler) {

        // setContentType exits early without a DataHandler
        when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        when(partInfo.getHref()).thenReturn("href");

        messagingService.setContentType(partInfo);
        verify(partInfo).setMime(MIME_TYPE_APPLICATION_UNKNOWN);
    }

    @Test
    void setContentType(@Mock PartInfo partInfo,
            @Mock PartProperty partProperty,
            @Mock DataHandler dataHandler) {

        when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);

        HashSet<PartProperty> partProperties = new HashSet<>();
        partProperties.add(partProperty);
        when(partInfo.getPartProperties()).thenReturn(partProperties);
        when(partProperty.getName()).thenReturn(MIME_TYPE);
        when(partProperty.getValue()).thenReturn("application/json");
        when(partInfo.getHref()).thenReturn("href");

        messagingService.setContentType(partInfo);
        verify(partInfo).setMime("application/json");
    }

    @Test
    void setPayloadsContentType_setsMimeTypeProperty_whenSentPayloadIsCompressed() {
        // given
        PartInfo partInfo = partInfoWith("application/gzip", partProperty("CompressionType", "application/gzip"), partProperty("MimeType", "text/xml"));

        // when
        messagingService.setPayloadsContentType(Collections.singletonList(partInfo), MSHRole.SENDING);

        // then
        assertEquals("text/xml", partInfo.getMime());
    }

    @Test
    void setPayloadsContentType_setsMimeTypeProperty_whenSentDataHandlerHasOtherType() {
        // given
        PartInfo partInfo = partInfoWith("application/octet-stream", partProperty("MimeType", "text/xml"));

        // when
        messagingService.setPayloadsContentType(Collections.singletonList(partInfo), MSHRole.SENDING);

        // then
        assertEquals("text/xml", partInfo.getMime());
    }

    @Test
    void setPayloadsContentType_setsDataHandlerType_whenSentPayloadHasBlankMimeTypeProperty() {
        // given
        PartInfo partInfo = partInfoWith("application/pdf", partProperty("MimeType", " "));

        // when
        messagingService.setPayloadsContentType(Collections.singletonList(partInfo), MSHRole.SENDING);

        // then
        assertEquals("application/pdf", partInfo.getMime());
    }

    @Test
    void setPayloadsContentType_setsDataHandlerType_whenSentPayloadHasNoMimeTypeProperty() {
        // given
        PartInfo partInfo = partInfoWith("application/pdf");

        // when
        messagingService.setPayloadsContentType(Collections.singletonList(partInfo), MSHRole.SENDING);

        // then
        assertEquals("application/pdf", partInfo.getMime());
    }

    @Test
    void storeIncomingPayload_buildsDataHandlerFromStoredContent_afterSavingPayload(@Mock PartInfo partInfo, @Mock UserMessage userMessage) throws IOException {
        // when
        messagingService.storeIncomingPayload(partInfo, userMessage, legConfiguration);

        // then
        InOrder inOrder = inOrder(payloadPersistence, partInfoService);
        inOrder.verify(payloadPersistence).storeIncomingPayload(partInfo, userMessage, legConfiguration);
        inOrder.verify(partInfoService).loadBinaryData(partInfo);
    }

    @Test
    void setPayloadsContentType_setsDataHandlerType_whenPayloadIsReceived() {
        // given
        PartInfo partInfo = partInfoWith("application/octet-stream", partProperty("MimeType", "text/xml"));

        // when
        messagingService.setPayloadsContentType(Collections.singletonList(partInfo), MSHRole.RECEIVING);

        // then
        assertEquals("application/octet-stream", partInfo.getMime());
    }

    private PartInfo partInfoWith(String dataHandlerType, PartProperty... partProperties) {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setPayloadDatahandler(new DataHandler(new ByteArrayDataSource(new byte[0], dataHandlerType)));
        partInfo.setPartProperties(new HashSet<>(Arrays.asList(partProperties)));
        return partInfo;
    }

    private PartProperty partProperty(String name, String value) {
        PartProperty partProperty = new PartProperty();
        partProperty.setName(name);
        partProperty.setValue(value);
        return partProperty;
    }
}
