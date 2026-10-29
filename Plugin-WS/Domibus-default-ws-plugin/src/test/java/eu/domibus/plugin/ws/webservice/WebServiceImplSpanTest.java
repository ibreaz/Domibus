package eu.domibus.plugin.ws.webservice;

import eu.domibus.ext.services.AuthenticationExtService;
import eu.domibus.ext.services.DateExtService;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.MessageAcknowledgeExtService;
import eu.domibus.ext.services.MessageExtService;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogService;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.generated.body.ObjectFactory;
import eu.domibus.plugin.ws.generated.body.RetrieveMessageRequest;
import eu.domibus.plugin.ws.generated.body.RetrieveMessageResponse;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.CollaborationInfo;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.MessageInfo;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.Messaging;
import eu.domibus.plugin.ws.generated.header.common.model.org.oasis_open.docs.ebxml_msg.ebms.v3_0.ns.core._200704.UserMessage;
import eu.domibus.plugin.ws.message.WSMessageLogEntity;
import eu.domibus.plugin.ws.message.WSMessageLogService;
import eu.domibus.plugin.ws.property.WSPluginPropertyManager;
import eu.domibus.telemetry.SpanNames;
import eu.domibus.test.common.SpanRecorderExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.xml.ws.Holder;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Checks the OpenTelemetry spans created while a backend downloads a message through the WS plugin.
 */
class WebServiceImplSpanTest {

    private static final String MESSAGE_ID = "downloaded-message-id";

    @RegisterExtension
    final SpanRecorderExtension spanRecorder = new SpanRecorderExtension();

    final WSMessageLogService wsMessageLogService = mock(WSMessageLogService.class);

    final MessageExtService messageExtService = mock(MessageExtService.class);

    final WSPluginImpl wsPlugin = mock(WSPluginImpl.class);

    final WebServiceImpl webService = new WebServiceImpl(mock(MessageAcknowledgeExtService.class), mock(WebServiceExceptionFactory.class),
            wsMessageLogService, mock(WSBackendMessageLogService.class), mock(DomainContextExtService.class), mock(WSPluginPropertyManager.class),
            mock(AuthenticationExtService.class), messageExtService, wsPlugin, mock(DateExtService.class));

    @Test
    void retrieveMessage_createsDownloadSpan_whenBackendRetrievesMessage() throws Exception {
        // given
        RetrieveMessageRequest retrieveMessageRequest = new RetrieveMessageRequest();
        retrieveMessageRequest.setMessageID(new ObjectFactory().createRetrieveMessageRequestMessageID(MESSAGE_ID));
        UserMessage userMessage = createUserMessage();
        when(messageExtService.cleanMessageIdentifier(MESSAGE_ID)).thenReturn(MESSAGE_ID);
        when(wsMessageLogService.findByMessageId(MESSAGE_ID)).thenReturn(new WSMessageLogEntity());
        when(wsPlugin.downloadMessage(MESSAGE_ID, null, true)).thenReturn(userMessage);
        Holder<RetrieveMessageResponse> retrieveMessageResponse = new Holder<>();
        Holder<Messaging> ebMSHeaderInfo = new Holder<>();

        // when
        webService.retrieveMessage(retrieveMessageRequest, retrieveMessageResponse, ebMSHeaderInfo);

        // then
        assertSame(userMessage, ebMSHeaderInfo.value.getUserMessage(), "downloaded user message returned");
        assertTrue(spanRecorder.getSpanNames().contains(SpanNames.PLUGIN_WS_DOWNLOAD), "WS download span created");
    }

    private UserMessage createUserMessage() {
        MessageInfo messageInfo = new MessageInfo();
        messageInfo.setMessageId(MESSAGE_ID);
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageInfo(messageInfo);
        userMessage.setCollaborationInfo(new CollaborationInfo());
        return userMessage;
    }
}
