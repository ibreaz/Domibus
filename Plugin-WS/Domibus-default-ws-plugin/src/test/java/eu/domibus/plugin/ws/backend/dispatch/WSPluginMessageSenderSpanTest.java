package eu.domibus.plugin.ws.backend.dispatch;

import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageStatus;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.backend.reliability.WSPluginBackendReliabilityService;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRule;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRulesService;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.message.WSMessageLogService;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.xml.soap.SOAPMessage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks the OpenTelemetry spans created while the WS plugin pushes a notification to the backend.
 */
class WSPluginMessageSenderSpanTest {

    private static final String RULE_NAME = "backendRule";

    private static final String ENDPOINT = "http://backend/notifications";

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    final WSPluginDispatchRulesService rulesService = mock(WSPluginDispatchRulesService.class);

    final WSPluginMessageBuilder messageBuilder = mock(WSPluginMessageBuilder.class);

    final WSPluginDispatcher dispatcher = mock(WSPluginDispatcher.class);

    final WSPluginMessageSender messageSender = new WSPluginMessageSender(mock(WSPluginBackendReliabilityService.class), rulesService,
            messageBuilder, dispatcher, mock(WSPluginImpl.class), mock(DomibusPropertyExtService.class), mock(WSMessageLogService.class));

    @Test
    void sendNotification_createsNotificationPushSpan_whenNotificationIsSentToBackend() {
        // given
        WSBackendMessageLogEntity backendMessage = new WSBackendMessageLogEntity();
        backendMessage.setRuleName(RULE_NAME);
        backendMessage.setType(WSBackendMessageType.RECEIVE_SUCCESS);
        WSPluginDispatchRule dispatchRule = mock(WSPluginDispatchRule.class);
        SOAPMessage notification = mock(SOAPMessage.class);
        when(rulesService.getRule(RULE_NAME)).thenReturn(dispatchRule);
        when(dispatchRule.getEndpoint()).thenReturn(ENDPOINT);
        when(messageBuilder.buildSOAPMessage(backendMessage)).thenReturn(notification);

        // when
        messageSender.sendNotification(backendMessage);

        // then
        verify(dispatcher).dispatch(notification, ENDPOINT);
        assertEquals(WSBackendMessageStatus.SENT, backendMessage.getBackendMessageStatus(), "notification marked as sent");
        assertTrue(spanRecorder.getSpanNames().contains(SpanNames.PLUGIN_WS_NOTIFICATION_PUSH), "WS notification push span created");
    }
}
