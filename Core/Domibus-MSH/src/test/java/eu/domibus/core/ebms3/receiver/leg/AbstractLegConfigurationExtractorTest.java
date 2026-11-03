package eu.domibus.core.ebms3.receiver.leg;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.messaging.MessagingException;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.message.MessageExchangeConfiguration;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Ionut Breaz
 * @since 5.2.2
 */
class AbstractLegConfigurationExtractorTest {

    private static final String MESSAGE_ID = "messageId@domibus.eu";

    private SoapMessage message;

    private Exchange exchange;

    private AbstractLegConfigurationExtractor extractor;

    @BeforeEach
    void setUp() {
        message = new SoapMessage(new MessageImpl());
        exchange = new ExchangeImpl();
        message.setExchange(exchange);
        extractor = createExtractor(message);
    }

    /**
     * The PMode key and the PMode service, action and sender party are put both on the message and on the exchange:
     * the interceptors that run later (e.g. for the response or a fault) and the trust verification read them from the exchange.
     */
    @Test
    void setUpMessage_putsPmodeKeyAndPmodeDataOnMessageAndExchange() {
        MessageExchangeConfiguration exchangeConfig = new MessageExchangeConfiguration("agreement", "blue_gw", "red_gw", "testService", "testAction", "pushTestcase1tc1Action");

        extractor.setUpMessage(exchangeConfig);

        Assertions.assertEquals(MESSAGE_ID, exchange.get(UserMessage.MESSAGE_ID_CONTEXT_PROPERTY));
        Assertions.assertEquals(exchangeConfig.getPmodeKey(), message.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));
        Assertions.assertEquals(exchangeConfig.getPmodeKey(), exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));

        UserMessagePmodeData exchangePmodeData = (UserMessagePmodeData) exchange.get(PModeConstants.USER_MESSAGE_PMODE_DATA);
        Assertions.assertNotNull(exchangePmodeData);
        Assertions.assertEquals("testService", exchangePmodeData.getServiceName());
        Assertions.assertEquals("testAction", exchangePmodeData.getActionName());
        Assertions.assertEquals("blue_gw", exchangePmodeData.getPartyName());
        Assertions.assertSame(exchangePmodeData, message.get(PModeConstants.USER_MESSAGE_PMODE_DATA));
    }

    /**
     * Without a PMode configuration only the message id is put on the exchange.
     */
    @Test
    void setUpMessage_withoutExchangeConfiguration_putsOnlyMessageId() {
        extractor.setUpMessage(null);

        Assertions.assertEquals(MESSAGE_ID, exchange.get(UserMessage.MESSAGE_ID_CONTEXT_PROPERTY));
        Assertions.assertNull(message.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));
        Assertions.assertNull(exchange.get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY));
        Assertions.assertNull(exchange.get(PModeConstants.USER_MESSAGE_PMODE_DATA));
    }

    /**
     * A SOAP message without an exchange cannot be processed.
     */
    @Test
    void setUpMessage_withoutExchange_throwsMessagingException() {
        SoapMessage messageWithoutExchange = new SoapMessage(new MessageImpl());
        AbstractLegConfigurationExtractor extractorWithoutExchange = createExtractor(messageWithoutExchange);

        MessagingException exception = Assertions.assertThrows(MessagingException.class, () -> extractorWithoutExchange.setUpMessage(null));

        Assertions.assertEquals(DomibusCoreErrorCode.DOM_007, exception.getError());
    }

    private AbstractLegConfigurationExtractor createExtractor(SoapMessage soapMessage) {
        return new AbstractLegConfigurationExtractor(soapMessage, null) {
            @Override
            protected String getMessageId() {
                return MESSAGE_ID;
            }

            @Override
            public void extractMessageConfiguration(SecurityProfile securityProfile) {
                // not used by these tests
            }
        };
    }
}
