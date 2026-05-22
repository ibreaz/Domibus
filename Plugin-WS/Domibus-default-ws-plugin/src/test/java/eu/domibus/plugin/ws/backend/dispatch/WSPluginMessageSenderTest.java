package eu.domibus.plugin.ws.backend.dispatch;

import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.ws.backend.WSBackendMessageLogEntity;
import eu.domibus.plugin.ws.backend.WSBackendMessageStatus;
import eu.domibus.plugin.ws.backend.WSBackendMessageType;
import eu.domibus.plugin.ws.backend.reliability.WSPluginBackendReliabilityService;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRule;
import eu.domibus.plugin.ws.backend.rules.WSPluginDispatchRulesService;
import eu.domibus.plugin.ws.backend.*;
import eu.domibus.plugin.ws.connector.WSPluginImpl;
import eu.domibus.plugin.ws.exception.WSPluginException;
import eu.domibus.plugin.ws.message.WSMessageLogService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;

import static eu.domibus.plugin.ws.property.WSPluginPropertyManager.PUSH_MARK_AS_DOWNLOADED;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.0
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "JUnitMalformedDeclaration"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginMessageSenderTest {

    public static final String RULE_NAME = "ruleName";
    public static final String END_POINT = "endpoint";
    public static final Long ID = 1L;
    public static final String MESSAGE_ID = "MessageId";
    @InjectMocks
    private WSPluginMessageSender wsPluginMessageSender;

    @Mock
    protected WSPluginMessageBuilder wsPluginMessageBuilder;

    @Mock
    protected WSPluginDispatcher wsPluginDispatcher;

    @Mock
    protected WSPluginDispatchRulesService wsPluginDispatchRulesService;

    @Mock
    protected WSPluginBackendReliabilityService reliabilityService;

    @Mock
    protected WSPluginImpl wsPlugin;

    @Mock
    protected WSBackendMessageLogDao wsBackendMessageLogDao;

    @Mock
    private DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    private WSMessageLogService wsMessageLogService;

    @Test
    public void sendSubmitMessage_noRule(@Mock WSBackendMessageLogEntity wsBackendMessageLogEntity) {

        when(wsBackendMessageLogEntity.getRuleName()).thenReturn(RULE_NAME);

        when(wsBackendMessageLogEntity.getType()).thenReturn(WSBackendMessageType.SUBMIT_MESSAGE);

        when(wsBackendMessageLogEntity.getEntityId()).thenReturn(ID);

        when(wsPluginDispatchRulesService.getRule(RULE_NAME)).thenReturn(null);

        Assertions.assertThrows(WSPluginException. class, () -> wsPluginMessageSender.sendNotification(wsBackendMessageLogEntity));
    }

    @Test
    public void sendSubmitMessageWhenMarkAsDownloadedTrue(@Mock WSBackendMessageLogEntity wsBackendMessageLogEntity,
            @Mock SOAPMessage soapMessage,
            @Mock WSPluginDispatchRule wsPluginDispatchRule,
            @Mock TransformerFactory transformerFactory) throws MessageNotFoundException, TransformerException {

        when(domibusPropertyExtService.getBooleanProperty(PUSH_MARK_AS_DOWNLOADED)).thenReturn(true);

        when(wsPluginMessageBuilder.buildSOAPMessage(wsBackendMessageLogEntity)).thenReturn(soapMessage);

        when(wsBackendMessageLogEntity.getRuleName()).thenReturn(RULE_NAME);

        when(wsBackendMessageLogEntity.getType()).thenReturn(WSBackendMessageType.SUBMIT_MESSAGE);

        when(wsBackendMessageLogEntity.getEntityId()).thenReturn(ID);

        when(wsBackendMessageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);

        when(wsPluginDispatchRulesService.getRule(RULE_NAME)).thenReturn(wsPluginDispatchRule);

        when(wsPluginDispatchRule.getEndpoint()).thenReturn(END_POINT);

        when(wsPluginDispatcher.dispatch(soapMessage, END_POINT)).thenReturn(soapMessage);

        wsPluginMessageSender.sendNotification(wsBackendMessageLogEntity);
        verify(wsBackendMessageLogEntity).setBackendMessageStatus(WSBackendMessageStatus.SENT);
        verify(wsPlugin).downloadMessage(MESSAGE_ID, null, true);

        verify(wsPluginMessageBuilder).buildSOAPMessage(wsBackendMessageLogEntity);

        verify(wsPluginDispatcher).dispatch(soapMessage, END_POINT);
    }

    @Test
    public void sendMessageSuccess(@Mock WSBackendMessageLogEntity wsBackendMessageLogEntity,
            @Mock SOAPMessage soapMessage,
            @Mock WSPluginDispatchRule wsPluginDispatchRule,
            @Mock TransformerFactory transformerFactory) throws TransformerException {

        when(wsPluginMessageBuilder.buildSOAPMessage(wsBackendMessageLogEntity)).thenReturn(soapMessage);

        when(wsBackendMessageLogEntity.getRuleName()).thenReturn(RULE_NAME);

        when(wsBackendMessageLogEntity.getType()).thenReturn(WSBackendMessageType.SEND_SUCCESS);

        when(wsBackendMessageLogEntity.getEntityId()).thenReturn(ID);

        when(wsBackendMessageLogEntity.getMessageId()).thenReturn(MESSAGE_ID);

        when(wsPluginDispatchRulesService.getRule(RULE_NAME)).thenReturn(wsPluginDispatchRule);

        when(wsPluginDispatchRule.getEndpoint()).thenReturn(END_POINT);

        when(wsPluginDispatcher.dispatch(soapMessage, END_POINT)).thenReturn(soapMessage);

        wsPluginMessageSender.sendNotification(wsBackendMessageLogEntity);
        verify(wsBackendMessageLogEntity).setBackendMessageStatus(WSBackendMessageStatus.SENT);

        verify(wsPluginMessageBuilder).buildSOAPMessage(wsBackendMessageLogEntity);

        verify(wsPluginDispatcher).dispatch(soapMessage, END_POINT);
    }

    @Test
    public void sendMessageSuccess_exception(
            @Mock WSBackendMessageLogEntity wsBackendMessageLogEntity,
            @Mock SOAPMessage soapMessage,
            @Mock WSPluginDispatchRule wsPluginDispatchRule) {

        when(wsPluginMessageBuilder.buildSOAPMessage(wsBackendMessageLogEntity)).thenReturn(soapMessage);

        when(wsBackendMessageLogEntity.getRuleName()).thenReturn(RULE_NAME);

        when(wsBackendMessageLogEntity.getType()).thenReturn(WSBackendMessageType.SEND_SUCCESS);

        when(wsBackendMessageLogEntity.getEntityId()).thenReturn(ID);

        when(wsPluginDispatchRulesService.getRule(RULE_NAME)).thenReturn(wsPluginDispatchRule);

        when(wsPluginDispatchRule.getEndpoint()).thenReturn(END_POINT);

        when(wsPluginDispatcher.dispatch(soapMessage, END_POINT)).thenThrow(new IllegalStateException("ERROR"));

        wsPluginMessageSender.sendNotification(wsBackendMessageLogEntity);
        verify(reliabilityService).handleReliability(wsBackendMessageLogEntity, wsPluginDispatchRule);
        verify(wsPluginMessageBuilder).buildSOAPMessage(wsBackendMessageLogEntity);

        verify(wsPluginDispatcher).dispatch(soapMessage, END_POINT);
    }
}