package eu.domibus.plugin.ws.connector;

import eu.domibus.common.DeliverMessageEvent;
import eu.domibus.common.MessageDeletedBatchEvent;
import eu.domibus.common.MessageDeletedEvent;
import eu.domibus.common.MessageReceiveFailureEvent;
import eu.domibus.common.MessageSendFailedEvent;
import eu.domibus.common.MessageSendSuccessEvent;
import eu.domibus.common.MessageStatusChangeEvent;
import eu.domibus.ext.services.BackendConnectorProviderExtService;
import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomainExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.ext.services.MessageExtService;
import eu.domibus.ext.services.MessagePullerExtService;
import eu.domibus.ext.services.MessageRetrieverExtService;
import eu.domibus.ext.services.MessageSubmitterExtService;
import eu.domibus.plugin.handler.MessagePuller;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.plugin.ws.backend.dispatch.WSPluginBackendService;
import eu.domibus.plugin.ws.backend.reliability.queue.WSSendMessageListenerContainer;
import eu.domibus.plugin.ws.initialize.WSPluginInitializer;
import eu.domibus.plugin.ws.message.WSMessageLogEntity;
import eu.domibus.plugin.ws.message.WSMessageLogService;
import eu.domibus.plugin.ws.property.WSPluginPropertyManager;
import eu.domibus.plugin.ws.webservice.StubDtoTransformer;
import org.hamcrest.MatcherAssert;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;

import static eu.domibus.messaging.MessageConstants.MESSAGE_DELETE_SCOPE;
import static eu.domibus.plugin.ws.backend.WSBackendMessageType.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginImplTest {

    public static final String MESSAGE_ID = "messageId";

    @Spy
    @InjectMocks
    private WSPluginImpl wsPlugin;

    @BeforeEach
    public void wireFieldInjectedCollaborators() {
        // WSPluginImpl only has a 7-arg constructor, so Mockito uses constructor injection and
        // skips field injection, leaving the inherited collaborators null.
        ReflectionTestUtils.setField(wsPlugin, "domainContextExtService", domainContextExtService);
        ReflectionTestUtils.setField(wsPlugin, "domainExtService", domainExtService);
        ReflectionTestUtils.setField(wsPlugin, "messageRetriever", messageRetriever);
        ReflectionTestUtils.setField(wsPlugin, "messageSubmitter", messageSubmitter);
        ReflectionTestUtils.setField(wsPlugin, "messagePuller", messagePuller);
        ReflectionTestUtils.setField(wsPlugin, "messageExtService", messageExtService);
        lenient().when(domainContextExtService.getCurrentDomain()).thenReturn(DomainDTO.DEFAULT_DOMAIN);
    }

    @Mock
    private StubDtoTransformer defaultTransformer;

    @Mock
    private WSMessageLogService wsMessageLogService;

    @Mock
    private WSPluginBackendService wsPluginBackendService;

    /**
     * {@link eu.domibus.plugin.AbstractBackendConnector} dependencies
     **/
    @Mock
    protected MessageRetriever messageRetriever;

    @Mock
    protected MessageSubmitter messageSubmitter;

    @Mock
    protected MessagePuller messagePuller;

    @Mock
    protected MessageExtService messageExtService;

    @Mock
    MessageRetrieverExtService messageRetrieverExtService;

    @Mock
    MessageSubmitterExtService messageSubmitterExtService;

    @Mock
    MessagePullerExtService messagePullerExtService;

    @Mock
    WSPluginPropertyManager wsPluginPropertyManager;

    @Mock
    BackendConnectorProviderExtService backendConnectorProviderExtService;

    @Mock
    DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    DomainContextExtService domainContextExtService;

    @Mock
    DomainExtService domainExtService;

    @Mock
    WSSendMessageListenerContainer wsSendMessageListenerContainer;

    @Mock
    WSPluginInitializer wsPluginInitializer;

    @Test
    public void deliverMessage(@Mock DeliverMessageEvent deliverMessageEvent,
            @Mock WSMessageLogEntity wsMessageLogEntity) {

        when(deliverMessageEvent.getMessageId()).thenReturn(MESSAGE_ID);

        wsPlugin.deliverMessage(deliverMessageEvent);
//        verify(wsMessageLogService).create(any());
        verify(wsPlugin).checkEnabled();
    }

    @Test
    public void sendSuccess(@Mock MessageSendSuccessEvent event) {
        when(event.getMessageId()).thenReturn(MESSAGE_ID);
        wsPlugin.messageSendSuccess(event);
        verify(wsPluginBackendService).send(event, SEND_SUCCESS);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    public void messageReceiveFailed(@Mock MessageReceiveFailureEvent event) {

        wsPlugin.messageReceiveFailed(event);
        verify(wsPluginBackendService).send(event, RECEIVE_FAIL);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    public void messageSendFailed(@Mock MessageSendFailedEvent event) {

        wsPlugin.messageSendFailed(event);
        verify(wsPluginBackendService).send(event, SEND_FAILURE);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    public void messageStatusChanged(@Mock MessageStatusChangeEvent event) {

        wsPlugin.messageStatusChanged(event);
        verify(wsPluginBackendService).send(event, MESSAGE_STATUS_CHANGE);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    void messageDeletedBatchEvent(@Mock MessageDeletedBatchEvent event) {
        MessageDeletedEvent deletedEvent = new MessageDeletedEvent();
        String messageId = "abc";
        deletedEvent.setMessageId(messageId);
        deletedEvent.addProperty(MESSAGE_DELETE_SCOPE, "some-scope");
        when(event.getMessageDeletedEvents()).thenReturn(Collections.singletonList(deletedEvent));

        wsPlugin.messageDeletedBatchEvent(event);
        Collection<String> messageIdCollection;
//        assertThat(messageIdCollection, contains(messageId));
//        verify(wsMessageLogService).deleteByMessageIds(messageIdCollection = any());

        verify(wsPluginBackendService).send(event, DELETED_BATCH);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    void messageDeletedEvent(@Mock MessageDeletedEvent event) {

        when(event.getMessageId()).thenReturn(MESSAGE_ID);

        when(event.getProps()).thenReturn(new HashMap<>());

        wsPlugin.messageDeletedEvent(event);
        verify(wsMessageLogService).deleteByMessageId(MESSAGE_ID);

        verify(wsPluginBackendService).send(event, DELETED);
        verify(wsPlugin).checkEnabled();
    }

    @Test
    public void getMessageSubmissionTransformer() {
        assertEquals(defaultTransformer, wsPlugin.getMessageSubmissionTransformer());
    }

    @Test
    public void getMessageRetrievalTransformer() {
        assertEquals(defaultTransformer, wsPlugin.getMessageRetrievalTransformer());
    }
}
