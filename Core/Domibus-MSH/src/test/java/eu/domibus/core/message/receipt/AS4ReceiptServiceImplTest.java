package eu.domibus.core.message.receipt;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.model.*;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.generator.id.MessageIdGenerator;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageHandlerService;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import eu.domibus.core.message.signal.SignalMessageDao;
import eu.domibus.core.message.splitandjoin.MessageGroupDao;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.core.util.TimestampDateFormatter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.soap.SOAPPart;
import javax.xml.transform.Source;
import javax.xml.transform.Templates;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMResult;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@SuppressWarnings({"ResultOfMethodCallIgnored", "rawtypes"})
@ExtendWith(MockitoExtension.class)
public class AS4ReceiptServiceImplTest {

    public static final String MESSAGE_ID = "messageId";
    @InjectMocks
    AS4ReceiptServiceImpl as4ReceiptService;

    @Mock
    private SecurityProviderService securityProviderService;

    @Mock
    protected UserMessageHandlerService userMessageHandlerService;
    @Mock
    private TimestampDateFormatter timestampDateFormatter;
    @Mock
    protected UserMessageService userMessageService;
    @Mock
    private MessageIdGenerator messageIdGenerator;
    @Mock
    protected UserMessageRawEnvelopeDao rawEnvelopeLogDao;
    @Mock
    private SignalMessageDao signalMessageDao;
    @Mock
    protected MessageGroupDao messageGroupDao;
    @Mock
    private UserMessageDao userMessageDao;
    @Mock
    protected MessageUtil messageUtil;
    @Mock
    protected SoapUtil soapUtil;
    @Mock
    protected XMLUtil xmlUtil;
    @Mock
    protected Ebms3Converter ebms3Converter;
    @Mock
    protected MshRoleDao mshRoleDao;
    @Mock
    protected MessageStatusDao messageStatusDao;
    @Mock
    protected ReceiptDao receiptDao;

    @Mock
    private LegConfiguration legConfiguration;

    @Mock
    private SignalMessageResult signalMessageResult;

    @Mock
    private UserMessage userMessage;

    @Mock
    private SignalMessageLog messageLog;

    @Mock
    private SOAPMessage soapResponseMessage;

    @Mock
    private SOAPMessage soapRequestMessage;

    /** Verifies receipt generation retains its stable SHA-256 messaging ID. */
    @Test
    void testGenerateReceipt_WithReliabilityAndResponseRequired() throws Exception {
        // Use a real digest so receipt generation retains its normal SHA-256 content.
        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
        Mockito.when(securityProviderService.sha256()).thenReturn(messageDigest);
        Source messageToReceiptTransform = Mockito.mock(Source.class);
        Transformer transformer = Mockito.mock(Transformer.class);
        DOMResult domResult = Mockito.mock(DOMResult.class);
        MessageFactory messageFactory = Mockito.mock(MessageFactory.class);
        SOAPPart soapPart = Mockito.mock(SOAPPart.class);
        Templates templates = Mockito.mock(Templates.class);

        Mockito.when(messageFactory.createMessage()).thenReturn(soapResponseMessage);
        Mockito.when(userMessage.getMessageId()).thenReturn("1234");
        Mockito.when(soapRequestMessage.getSOAPPart()).thenReturn(soapPart);
        Mockito.when(xmlUtil.getMessageFactorySoap12()).thenReturn(messageFactory);
        Mockito.when(messageIdGenerator.generateReceiptMessageId()).thenReturn("1234");
        Mockito.when(timestampDateFormatter.generateTimestamp()).thenReturn("mydate");
        Mockito.when(soapPart.getContent()).thenReturn(messageToReceiptTransform);
        Mockito.when(templates.newTransformer()).thenReturn(transformer);
        // the service lazily builds its own Templates unless one is already set
        ReflectionTestUtils.setField(as4ReceiptService, "templates", templates);
        Mockito.when(soapResponseMessage.getSOAPPart()).thenReturn(soapPart);

        as4ReceiptService.generateReceipt(soapRequestMessage, userMessage, ReplyPattern.RESPONSE, false, false, false);

        Mockito.verify(transformer, Mockito.times(4)).setParameter(Mockito.anyString(), Mockito.any());
        Mockito.verify(transformer).setParameter("wsuId", "_103ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4");
        Mockito.verify(transformer).transform(Mockito.eq(messageToReceiptTransform), Mockito.any(DOMResult.class));
        Mockito.verify(soapPart).setContent(Mockito.any(Source.class));
    }

    /** Verifies transformation errors remain ebMS errors after digest-provider delegation. */
    @Test
    void testGenerateReceipt_TransformException() throws Exception {
        // Use a real digest so receipt generation retains its normal SHA-256 content.
        MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
        Mockito.when(securityProviderService.sha256()).thenReturn(messageDigest);
        Source messageToReceiptTransform = Mockito.mock(Source.class);
        Transformer transformer = Mockito.mock(Transformer.class);
        DOMResult domResult = Mockito.mock(DOMResult.class);
        SOAPPart soapPart = Mockito.mock(SOAPPart.class);
        MessageFactory messageFactory = Mockito.mock(MessageFactory.class);
        Templates templates = Mockito.mock(Templates.class);

        Mockito.when(xmlUtil.getMessageFactorySoap12()).thenReturn(messageFactory);
        Mockito.when(messageFactory.createMessage()).thenReturn(soapResponseMessage);
        Mockito.when(soapRequestMessage.getSOAPPart()).thenReturn(soapPart);
        Mockito.when(soapPart.getContent()).thenReturn(messageToReceiptTransform);
        Mockito.when(templates.newTransformer()).thenReturn(transformer);
        // the service lazily builds its own Templates unless one is already set
        ReflectionTestUtils.setField(as4ReceiptService, "templates", templates);
        Mockito.when(messageIdGenerator.generateReceiptMessageId()).thenReturn("1234");
        Mockito.when(timestampDateFormatter.generateTimestamp()).thenReturn("mydate");
        Mockito.doThrow(new TransformerException("TEST Transformer Exception"))
                .when(transformer).transform(Mockito.eq(messageToReceiptTransform), Mockito.any(DOMResult.class));
        Mockito.when(userMessage.getMessageId()).thenReturn(MESSAGE_ID);

        try {
            as4ReceiptService.generateReceipt(soapRequestMessage, userMessage, ReplyPattern.RESPONSE, false, false, false);
            fail("Expected Transformer exception to be raised !!!");
        } catch (EbMS3Exception e) {
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0201, e.getEbMS3ErrorCode());
        }

        Mockito.verify(transformer, Mockito.times(4)).setParameter(Mockito.anyString(), Mockito.any());
    }


    @Test
    void testSaveResponse() throws SOAPException, EbMS3Exception {
        Ebms3Messaging ebms3Messaging = Mockito.mock(Ebms3Messaging.class);
        SignalMessage signalMessage = Mockito.mock(SignalMessage.class);
        MSHRoleEntity mshRoleEntity = Mockito.mock(MSHRoleEntity.class);

        Mockito.when(messageUtil.getMessagingWithDom(soapResponseMessage)).thenReturn(ebms3Messaging);
        Mockito.when(ebms3Converter.convertFromEbms3(ebms3Messaging)).thenReturn(signalMessageResult);
        Mockito.when(signalMessageResult.getSignalMessage()).thenReturn(signalMessage);
        Mockito.when(mshRoleDao.findByValue(MSHRole.SENDING)).thenReturn(mshRoleEntity);

        as4ReceiptService.generateResponse(soapResponseMessage, false);

        Mockito.verify(signalMessage).setMshRole(mshRoleEntity);
    }

    @Test
    void testGenerateReceipt_NoReliability() throws EbMS3Exception {
        as4ReceiptService.generateReceipt(soapRequestMessage, userMessage, ReplyPattern.CALLBACK, false, false, false);
        // No exception means success; further verification can be added if needed
    }

}
