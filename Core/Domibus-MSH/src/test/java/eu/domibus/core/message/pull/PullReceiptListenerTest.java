package eu.domibus.core.message.pull;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ReceiptEntity;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Security;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.xml.soap.SOAPMessage;

import static org.mockito.Mockito.*;

import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.1
 */
@SuppressWarnings("ConstantConditions")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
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

    @BeforeEach
    public void setUpLegConfiguration() {
        // the listener resolves the leg by name before building the receipt
        LegConfiguration legConfiguration = new LegConfiguration();
        legConfiguration.setName("leg");
        Security security = new Security();
        security.setSecurityProfile(SecurityProfile.RSA);
        legConfiguration.setSecurity(security);
        lenient().when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        lenient().when(securityProfileProvider.getSecurityProfileConfigurationForSending(any(), any()))
                .thenReturn(mock(SecurityProfileConfiguration.class));
        // the entity id is resolved from the message id when the JMS property is absent
        eu.domibus.api.model.UserMessage pulledUserMessage = mock(eu.domibus.api.model.UserMessage.class);
        lenient().when(pulledUserMessage.getEntityId()).thenReturn(1L);
        lenient().when(userMessageService.getByMessageId("refToMessageId", MSHRole.RECEIVING)).thenReturn(pulledUserMessage);
    }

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
