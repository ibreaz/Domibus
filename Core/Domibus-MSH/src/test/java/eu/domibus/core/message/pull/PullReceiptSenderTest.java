package eu.domibus.core.message.pull;

import eu.domibus.api.ebms3.model.Ebms3Error;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.util.MessageUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.when;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.when;

/**
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PullReceiptSenderTest {

    @Mock
    private MSHDispatcher mshDispatcher;

    @Mock
    protected MessageUtil messageUtil;

    @InjectMocks
    private PullReceiptSender pullReceiptSender;

    static MessageFactory messageFactory = null;

    @BeforeAll
    public static void init() throws SOAPException {
        messageFactory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
    }

    @Test
    public void sendReceiptOKTest(@Mock SOAPMessage soapMessage,
            @Mock LegConfiguration legConfiguration,
            @Mock MessageExchangeConfiguration exchangeConfig,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws EbMS3Exception {
        final String endpoint = "http://localhost:8080/domibus/services/msh";
        final String messsageId = "123123123123@domibus.eu";

        when(mshDispatcher.dispatch(soapMessage, endpoint, false, securityProfileConfiguration, legConfiguration, exchangeConfig.getPmodeKey())).thenReturn(null);

        pullReceiptSender.sendReceipt(soapMessage, endpoint, securityProfileConfiguration, legConfiguration, exchangeConfig, messsageId);
    }

    @Test
    void sendReceiptNotSignalTest(@Mock SOAPMessage soapMessage, @Mock LegConfiguration legConfiguration, @Mock MessageExchangeConfiguration exchangeConfig,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {
        final String endpoint = "http://localhost:8080/domibus/services/msh";
        final String messsageId = "123123123123@domibus.eu";
        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        Ebms3Error error = new Ebms3Error();
        error.setErrorCode(ErrorCode.EBMS_0001.getErrorCodeName());
        error.setErrorDetail("Some details about the test error");
        error.setRefToMessageInError(messsageId);
        signalMessage.getError().add(error);
        Ebms3Messaging messaging = new Ebms3Messaging();
        messaging.setSignalMessage(signalMessage);
        when(mshDispatcher.dispatch(soapMessage, endpoint, false, securityProfileConfiguration, legConfiguration, exchangeConfig.getPmodeKey())).thenReturn(messageFactory.createMessage());
        when(messageUtil.getMessage(any(SOAPMessage.class))).thenReturn(messaging);

        Assertions.assertThrows(EbMS3Exception.class,
                () -> pullReceiptSender.sendReceipt(soapMessage, endpoint, securityProfileConfiguration, legConfiguration, exchangeConfig, messsageId));
    }

    @Test
    public void sendReceiptNullSignalTest(@Mock SOAPMessage soapMessage, @Mock LegConfiguration legConfiguration, @Mock MessageExchangeConfiguration exchangeConfig,
            @Mock SecurityProfileConfiguration securityProfileConfiguration) throws Exception {
        final String endpoint = "http://localhost:8080/domibus/services/msh";
        final String messsageId = "123123123123@domibus.eu";
        Ebms3Messaging messaging = new Ebms3Messaging();
        messaging.setSignalMessage(null);
        when(mshDispatcher.dispatch(soapMessage, endpoint, false, securityProfileConfiguration, legConfiguration, exchangeConfig.getPmodeKey())).thenReturn(messageFactory.createMessage());
        when(messageUtil.getMessage(any(SOAPMessage.class))).thenReturn(messaging);

        pullReceiptSender.sendReceipt(soapMessage, endpoint, securityProfileConfiguration, legConfiguration, exchangeConfig, messsageId);

    }

}
