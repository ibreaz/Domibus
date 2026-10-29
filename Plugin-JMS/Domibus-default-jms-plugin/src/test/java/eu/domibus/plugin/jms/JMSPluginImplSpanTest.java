package eu.domibus.plugin.jms;

import com.codahale.metrics.MetricRegistry;
import eu.domibus.common.MessageReceiveFailureEvent;
import eu.domibus.common.MessageSendSuccessEvent;
import eu.domibus.common.NotificationType;
import eu.domibus.ext.domain.JmsMessageDTO;
import eu.domibus.ext.services.AuthenticationExtService;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.JMSExtService;
import eu.domibus.ext.services.TsidUtilExtService;
import eu.domibus.plugin.jms.property.JmsPluginPropertyManager;
import eu.domibus.telemetry.SpanAttributes;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.jms.core.JmsOperations;
import org.springframework.jms.support.destination.JndiDestinationResolver;

import java.util.HashMap;

import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_REPLY;
import static eu.domibus.plugin.jms.JMSMessageConstants.JMSPLUGIN_QUEUE_REPLY_ROUTING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Checks the OpenTelemetry spans created while the JMS plugin sends notifications to the backend queues.
 */
class JMSPluginImplSpanTest {

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    final JMSExtService jmsExtService = mock(JMSExtService.class);

    final JMSPluginQueueService jmsPluginQueueService = mock(JMSPluginQueueService.class);

    final JmsOperations mshToBackendTemplate = mock(JmsOperations.class);

    JMSPluginImpl jmsPlugin;

    @BeforeEach
    void setUp() {
        jmsPlugin = spy(new JMSPluginImpl(mock(MetricRegistry.class), jmsExtService, mock(DomainContextExtService.class),
                jmsPluginQueueService, mshToBackendTemplate, mock(JMSMessageTransformer.class), mock(JndiDestinationResolver.class),
                mock(JmsPluginPropertyManager.class), mock(TsidUtilExtService.class), mock(AuthenticationExtService.class)));
        doNothing().when(jmsPlugin).checkEnabled();
    }

    @Test
    void messageSendSuccess_createsNotificationSendSpanWithType_whenNotificationIsSentToReplyQueue() {
        // given
        MessageSendSuccessEvent event = new MessageSendSuccessEvent(1L, "sent-message-id", new HashMap<>());
        when(jmsPluginQueueService.getJMSQueue(any(), eq(JMSPLUGIN_QUEUE_REPLY), eq(JMSPLUGIN_QUEUE_REPLY_ROUTING))).thenReturn("replyQueue");

        // when
        jmsPlugin.messageSendSuccess(event);

        // then
        verify(jmsExtService).sendMapMessageToQueue(any(JmsMessageDTO.class), eq("replyQueue"), eq(mshToBackendTemplate));
        assertNotificationSpan(NotificationType.MESSAGE_SEND_SUCCESS);
    }

    @Test
    void messageReceiveFailed_createsNotificationSendSpanWithType_whenNotificationIsSentToErrorQueue() {
        // given
        MessageReceiveFailureEvent event = new MessageReceiveFailureEvent();
        event.setMessageId("received-message-id");
        event.setMessageEntityId(2L);
        when(jmsPluginQueueService.getJMSQueue(any(), eq(JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR), eq(JMSPLUGIN_QUEUE_CONSUMER_NOTIFICATION_ERROR_ROUTING)))
                .thenReturn("errorQueue");

        // when
        jmsPlugin.messageReceiveFailed(event);

        // then
        verify(jmsExtService).sendMapMessageToQueue(any(JmsMessageDTO.class), eq("errorQueue"), eq(mshToBackendTemplate));
        assertNotificationSpan(NotificationType.MESSAGE_RECEIVED_FAILURE);
    }

    private void assertNotificationSpan(NotificationType expectedType) {
        SpanData notificationSpan = spanRecorder.findSpan(SpanNames.PLUGIN_JMS_NOTIFICATION_SEND);
        assertNotNull(notificationSpan, "JMS notification span created");
        assertEquals(expectedType.name(), notificationSpan.getAttributes().get(AttributeKey.stringKey(SpanAttributes.NOTIFICATION_TYPE)), "notification type on span");
    }
}
