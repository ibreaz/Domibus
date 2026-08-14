package eu.domibus.core.message.pull;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ReceiptEntity;
import eu.domibus.api.model.SignalMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.ReceiptDao;
import eu.domibus.core.message.nonrepudiation.NonRepudiationService;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.JmsUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.messaging.MessageConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.jms.JMSException;
import javax.jms.Message;
import javax.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;

import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.1
 */
@SuppressWarnings("ConstantConditions")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class PullReceiptListenerTest {

    @InjectMocks
    private PullReceiptListener pullReceiptListener;

    @Mock
    protected PullReceiptSender pullReceiptSender;

    @Mock
    SecurityProfileProviderImpl securityProfileProvider;

    @Mock
    protected PModeProvider pModeProvider;


    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    private EbMS3MessageBuilder messageBuilder;

    @Mock
    private UserMessageService userMessageService;

    @Mock
    private ReceiptDao receiptDao;

    @Mock
    SoapUtil soapUtil;

    @Mock
    JmsUtil jmsUtil;

    @Mock
    NonRepudiationService nonRepudiationService;

    private final String pModeKey = new MessageExchangeConfiguration("agreementName", "senderParty", "receiverParty", "service", "action", "leg").getPmodeKey();

    @Test
    public void onMessageTest_retry(@Mock Message message, @Mock ReceiptEntity receiptEntity) throws JMSException, EbMS3Exception {

        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");

        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn("refToMessageId");

        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);

        when(receiptDao.findBySignalRefToMessageIdAndRole("refToMessageId", MSHRole.SENDING)).thenReturn(null);

        when(message.propertyExists(MessageConstants.RETRY_COUNT)).thenReturn(true);

        when(message.getIntProperty(MessageConstants.RETRY_COUNT)).thenReturn(1);

        pullReceiptListener.onMessage(message);
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));

        verify(userMessageService).scheduleSendingPullReceipt(eq("refToMessageId"), anyLong(), eq(pModeKey), eq(2));
    }

    @Test
    public void onMessageTest_maxRetry(@Mock Message message, @Mock ReceiptEntity receiptEntity) throws JMSException, EbMS3Exception {

        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");

        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn("refToMessageId");

        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);

        when(receiptDao.findBySignalRefToMessageIdAndRole("refToMessageId", MSHRole.SENDING)).thenReturn(null);

        when(message.propertyExists(MessageConstants.RETRY_COUNT)).thenReturn(true);

        when(message.getIntProperty(MessageConstants.RETRY_COUNT)).thenReturn(5);

        pullReceiptListener.onMessage(message);
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));

        verify(userMessageService, never()).scheduleSendingPullReceipt(eq("refToMessageId"), anyLong(), eq(pModeKey), eq(1));
    }

    @Test
    public void onMessageTestNoRetry(@Mock Message message) throws JMSException, EbMS3Exception {

        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");

        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn("refToMessageId");

        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);

        when(receiptDao.findBySignalRefToMessageIdAndRole("refToMessageId", MSHRole.SENDING)).thenReturn(null);

        pullReceiptListener.onMessage(message);
        verify(userMessageService).scheduleSendingPullReceipt(eq("refToMessageId"), anyLong(), eq(pModeKey), eq(1));
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));
    }
}
