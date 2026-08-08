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

import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;

import static org.mockito.Mockito.*;

/**
 * @author idragusa
 * @since 4.1
 */
@SuppressWarnings("ConstantConditions")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PullReceiptListenerTest {
    @Test
    public void onMessageTest_success(@Mock Message message, @Mock ReceiptEntity receiptEntity, @Mock SignalMessage signalMessage) throws JMSException, EbMS3Exception, TransformerException {
        String refToMessageId = "refToMessageId";
        long userMessageEntityId = 123L;
        long signalMessageEntityId = 456L;

        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");
        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn(refToMessageId);
        when(message.getStringProperty(MessageConstants.MESSAGE_ENTITY_ID)).thenReturn(String.valueOf(userMessageEntityId));
        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);

        when(receiptDao.findBySignalRefToMessageIdAndRole(refToMessageId, MSHRole.SENDING)).thenReturn(receiptEntity);
        when(receiptEntity.getSignalMessage()).thenReturn(signalMessage);
        when(receiptEntity.getEntityId()).thenReturn(signalMessageEntityId);
        when(receiptEntity.getRawXML()).thenReturn("<xml></xml>".getBytes());
        when(signalMessage.getSignalMessageId()).thenReturn("signalId");

        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(legConfiguration.getName()).thenReturn("legName");
        when(pModeProvider.getLegConfigurationByName(anyString())).thenReturn(legConfiguration);
        eu.domibus.common.model.configuration.Security security = mock(eu.domibus.common.model.configuration.Security.class);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(security.getSecurityProfile()).thenReturn("RSA");
        SecurityProfileConfiguration securityProfileConfiguration = mock(SecurityProfileConfiguration.class);
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("RSA")).thenReturn(securityProfileConfiguration);

        SOAPMessage soapMessage = mock(SOAPMessage.class);
        when(messageBuilder.buildSOAPMessage(any(), any())).thenReturn(soapMessage);
        when(soapUtil.getRawXMLMessage(soapMessage)).thenReturn("<soap></soap>");

        Party receiverParty = mock(Party.class);
        when(pModeProvider.getPartyByName(anyString())).thenReturn(receiverParty);
        when(receiverParty.getEndpoint()).thenReturn("http://endpoint");

        pullReceiptListener.onMessage(message);

        verify(pullReceiptSender).sendReceipt(eq(soapMessage), any(), any(), any(), any(), eq(refToMessageId));
        // Verify that it uses the SIGNAL message entity ID, not the USER message entity ID
        verify(nonRepudiationService).saveSignalMessageRawEnvelopeInANewTransaction(eq("<soap></soap>"), eq(signalMessageEntityId));
    }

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

        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(legConfiguration.getName()).thenReturn("legName");
        when(pModeProvider.getLegConfigurationByName(anyString())).thenReturn(legConfiguration);
        eu.domibus.common.model.configuration.Security security = mock(eu.domibus.common.model.configuration.Security.class);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(security.getSecurityProfile()).thenReturn("RSA");
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("RSA")).thenReturn(mock(SecurityProfileConfiguration.class));

        pullReceiptListener.onMessage(message);
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));

        verify(userMessageService).scheduleSendingPullReceipt(eq("refToMessageId"), any(), eq(pModeKey), eq(2));
    }

    @Test
    public void onMessageTest_maxRetry(@Mock Message message, @Mock ReceiptEntity receiptEntity) throws JMSException, EbMS3Exception {
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");
        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn("refToMessageId");
        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);
        when(receiptDao.findBySignalRefToMessageIdAndRole("refToMessageId", MSHRole.SENDING)).thenReturn(null);
        when(message.propertyExists(MessageConstants.RETRY_COUNT)).thenReturn(true);
        when(message.getIntProperty(MessageConstants.RETRY_COUNT)).thenReturn(5);

        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(legConfiguration.getName()).thenReturn("legName");
        when(pModeProvider.getLegConfigurationByName(anyString())).thenReturn(legConfiguration);
        eu.domibus.common.model.configuration.Security security = mock(eu.domibus.common.model.configuration.Security.class);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(security.getSecurityProfile()).thenReturn("RSA");
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("RSA")).thenReturn(mock(SecurityProfileConfiguration.class));

        pullReceiptListener.onMessage(message);
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));

        verify(userMessageService, never()).scheduleSendingPullReceipt(eq("refToMessageId"), any(), eq(pModeKey), eq(1));
    }

    @Test
    public void onMessageTestNoRetry(@Mock Message message) throws JMSException, EbMS3Exception {
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn("mydomain");
        when(message.getStringProperty(UserMessageService.PULL_RECEIPT_REF_TO_MESSAGE_ID)).thenReturn("refToMessageId");
        when(message.getStringProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY)).thenReturn(pModeKey);
        when(receiptDao.findBySignalRefToMessageIdAndRole("refToMessageId", MSHRole.SENDING)).thenReturn(null);

        LegConfiguration legConfiguration = mock(LegConfiguration.class);
        when(legConfiguration.getName()).thenReturn("legName");
        when(pModeProvider.getLegConfigurationByName(anyString())).thenReturn(legConfiguration);
        eu.domibus.common.model.configuration.Security security = mock(eu.domibus.common.model.configuration.Security.class);
        when(legConfiguration.getSecurity()).thenReturn(security);
        when(security.getSecurityProfile()).thenReturn("RSA");
        when(securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("RSA")).thenReturn(mock(SecurityProfileConfiguration.class));

        pullReceiptListener.onMessage(message);
        verify(userMessageService).scheduleSendingPullReceipt(eq("refToMessageId"), any(), eq(pModeKey), eq(1));
        verify(pullReceiptSender, never()).sendReceipt(any(SOAPMessage.class), anyString(), any(SecurityProfileConfiguration.class),
                any(LegConfiguration.class), any(MessageExchangeConfiguration.class), eq("refToMessageId"));
    }
}
