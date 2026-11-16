package eu.domibus.core.ebms3.receiver.leg;

import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3Receipt;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.message.acknowledge.MessageAcknowledgeException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static eu.domibus.core.crypto.TrustContextUserMessageResolver.ANSWERED_USER_MESSAGE;
import static org.mockito.Mockito.when;

/**
 * Resolving the leg of a receipt or error received as a request, e.g. the receipt a trader sends after pulling a
 * UserMessage from this access point.
 *
 * @author Ionut Breaz
 * @since 6.0
 */
@ExtendWith(MockitoExtension.class)
class ReceiptLegConfigurationExtractorTest {

    private static final String PULLED_MESSAGE_ID = "pulled-message-id";

    @Mock
    private UserMessageDao userMessageDao;

    @Mock
    private UserMessageLogDao userMessageLogDao;

    @Mock
    private PModeProvider pModeProvider;

    @Test
    @DisplayName("The exchange carries the UserMessage the receipt answers and its PMode data, for the trust check")
    void extractMessageConfiguration_receiptForSentUserMessage_exchangeCarriesTheAnsweredUserMessage() throws Exception {
        UserMessage pulledMessage = new UserMessage();
        when(userMessageDao.findByMessageId(PULLED_MESSAGE_ID, MSHRole.SENDING)).thenReturn(pulledMessage);
        MessageExchangeConfiguration pulledMessageExchange = new MessageExchangeConfiguration("agreementV1.0", "sti-taxud", "BE00000001", "c2t", "IE3R01", "pull_c2t_IE3R01");
        when(pModeProvider.findUserMessageExchangeContext(pulledMessage, MSHRole.SENDING, ProcessingType.PULL)).thenReturn(pulledMessageExchange);
        SoapMessage receipt = receiptMessage();

        extractor(receipt, PULLED_MESSAGE_ID).extractMessageConfiguration(null);

        Exchange exchange = receipt.getExchange();
        Assertions.assertSame(pulledMessage, exchange.get(ANSWERED_USER_MESSAGE));
        UserMessagePmodeData pmodeData = (UserMessagePmodeData) exchange.get(PModeConstants.USER_MESSAGE_PMODE_DATA);
        Assertions.assertEquals("c2t", pmodeData.getServiceName());
        Assertions.assertEquals("IE3R01", pmodeData.getActionName());
    }

    @ParameterizedTest(name = "RefToMessageId [{0}]")
    @NullSource
    @ValueSource(strings = "unknown-message-id")
    @DisplayName("A receipt or error that answers no UserMessage sent by this access point is rejected before the trust check")
    void extractMessageConfiguration_noSentUserMessageForRefToMessageId_rejected(String refToMessageId) {
        SoapMessage receipt = receiptMessage();
        LegConfigurationExtractor extractor = extractor(receipt, refToMessageId);

        Assertions.assertThrows(MessageAcknowledgeException.class, () -> extractor.extractMessageConfiguration(null));
        Assertions.assertNull(receipt.getExchange().get(ANSWERED_USER_MESSAGE));
    }

    private LegConfigurationExtractor extractor(SoapMessage receipt, String refToMessageId) {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("receipt-message-id");
        messageInfo.setRefToMessageId(refToMessageId);
        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);
        signalMessage.setReceipt(new Ebms3Receipt());
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.setSignalMessage(signalMessage);
        return new ReceiptLegConfigurationExtractor(receipt, ebms3Messaging, userMessageDao, userMessageLogDao, pModeProvider);
    }

    private static SoapMessage receiptMessage() {
        SoapMessage receipt = new SoapMessage(new MessageImpl());
        receipt.setExchange(new ExchangeImpl());
        return receipt;
    }
}
