package eu.domibus.core.message;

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
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashSet;

import static eu.domibus.common.model.configuration.Payload_.MIME_TYPE;
import static eu.domibus.core.message.MessagingServiceImpl.MIME_TYPE_APPLICATION_UNKNOWN;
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
    @Disabled("EDELIVERY-16641")
    void testStoreSourceMessagePayloads(@Mock UserMessage userMessage,
            @Mock MSHRole mshRole,
            @Mock LegConfiguration legConfiguration,
            @Mock String backendName) {

        String messageId = "123";
        Long messageEntityId = 1L;
        when(userMessage.getMessageId()).thenReturn(messageId);
        when(userMessage.getEntityId()).thenReturn(messageEntityId);

        messagingService.storeSourceMessagePayloads(userMessage, null, mshRole, legConfiguration, backendName, false);
        verify(userMessageService).scheduleSourceMessageSending(messageId, messageEntityId);

        verify(messagingService).storePayloads(userMessage, null, mshRole, legConfiguration, backendName, false);
    }

    @Test
    void testStoreMessageCalls(@Mock final UserMessage userMessage) {
        messagingService.storeMessagePayloads(userMessage, null, MSHRole.SENDING, legConfiguration, "backend");
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void setContentType_unknown(@Mock PartInfo partInfo) {

        when(partInfo.getHref()).thenReturn("href");

        messagingService.setContentType(partInfo);
        verify(partInfo).setMime(MIME_TYPE_APPLICATION_UNKNOWN);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void setContentType(@Mock PartInfo partInfo,
            @Mock PartProperty partProperty) {

        HashSet<PartProperty> partProperties = new HashSet<>();
        partProperties.add(partProperty);
        when(partInfo.getPartProperties()).thenReturn(partProperties);
        when(partProperty.getName()).thenReturn(MIME_TYPE);
        when(partProperty.getValue()).thenReturn("application/json");
        when(partInfo.getHref()).thenReturn("href");

        messagingService.setContentType(partInfo);
        verify(partInfo).setMime("application/json");
    }
}
