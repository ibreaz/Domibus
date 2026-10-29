package eu.domibus.core.message;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.telemetry.SpanAttributes;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Checks the OpenTelemetry spans created while the payloads of a user message are stored.
 */
@ExtendWith(MockitoExtension.class)
class MessagingServiceImplSpanTest {

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    @Mock
    LegConfiguration legConfiguration;

    @InjectMocks
    MessagingServiceImpl messagingService;

    @Test
    void storeMessagePayloads_createsPayloadStoreSpanWithRole_whenReceivedMessageIsStored() throws Exception {
        // given
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("received-message-id");

        // when
        messagingService.storeMessagePayloads(userMessage, new ArrayList<>(), MSHRole.RECEIVING, legConfiguration, "backend");

        // then
        SpanData payloadStoreSpan = spanRecorder.findSpan(SpanNames.PAYLOAD_STORE);
        assertNotNull(payloadStoreSpan, "payload store span created");
        assertEquals(MSHRole.RECEIVING.name(), payloadStoreSpan.getAttributes().get(AttributeKey.stringKey(SpanAttributes.MESSAGE_ROLE)), "message role on span");
    }
}
