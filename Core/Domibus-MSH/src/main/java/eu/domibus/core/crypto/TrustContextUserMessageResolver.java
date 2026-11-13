package eu.domibus.core.crypto;

import eu.domibus.api.crypto.CryptoException;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.model.UserMessage;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.mapper.Ebms3MessagingUserMessageDtoMapper;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.ext.domain.PartyIdDTO;
import eu.domibus.ext.domain.PartyInfoDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageUtils;
import org.springframework.stereotype.Service;

import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.stream.XMLStreamException;
import javax.xml.transform.TransformerException;
import java.util.Set;

import static eu.domibus.api.pmode.PModeConstants.PMODE_KEY_CONTEXT_PROPERTY;
import static eu.domibus.api.pmode.PModeConstants.USER_MESSAGE_PMODE_DATA;
import static eu.domibus.messaging.MessageConstants.EMBS3_MESSAGING_OBJECT;

/**
 * Finds, for a received message whose signing certificate is being verified, the UserMessage that the IAM provider
 * gets in the {@link eu.domibus.core.crypto.spi.model.TrustContext}: the received UserMessage itself, or, for a
 * received receipt or error, the UserMessage this access point sent and the signal answers; and the party of that
 * UserMessage expected to have signed the received message.
 *
 * @author Ionut Breaz
 * @since 6.0
 */
@Service
public class TrustContextUserMessageResolver {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TrustContextUserMessageResolver.class);

    /**
     * Exchange property holding the {@link UserMessage} sent by this access point that a receipt or error received as
     * a request answers. Set when the leg of that signal is resolved, from the UserMessage found by its RefToMessageId.
     */
    public static final String ANSWERED_USER_MESSAGE = "ANSWERED_USER_MESSAGE";

    /**
     * Property of a {@link SOAPMessage} sent by this access point holding its ebMS header ({@link Ebms3Messaging}). Set
     * when the message is built, so the UserMessage that a response answers is known without parsing that header again.
     */
    public static final String SENT_EBMS3_MESSAGING = "SENT_EBMS3_MESSAGING";

    protected final Ebms3MessagingUserMessageDtoMapper ebms3MessagingUserMessageDtoMapper;

    protected final Ebms3Converter ebms3Converter;

    protected final MessageUtil messageUtil;

    public TrustContextUserMessageResolver(Ebms3MessagingUserMessageDtoMapper ebms3MessagingUserMessageDtoMapper,
                                           Ebms3Converter ebms3Converter,
                                           MessageUtil messageUtil) {
        this.ebms3MessagingUserMessageDtoMapper = ebms3MessagingUserMessageDtoMapper;
        this.ebms3Converter = ebms3Converter;
        this.messageUtil = messageUtil;
    }

    /**
     * Returns the UserMessage of the received message, or null when the received message is not a UserMessage or its
     * ebMS header is not known yet (always the case for a response received by this access point as a client).
     */
    public UserMessageDTO getReceivedUserMessage(Message receivedMessage) {
        Ebms3Messaging ebms3Messaging = (Ebms3Messaging) receivedMessage.getExchange().get(EMBS3_MESSAGING_OBJECT);
        return ebms3MessagingUserMessageDtoMapper.convertFromEbms3MessagingToUserMessageDto(ebms3Messaging);
    }

    /**
     * Returns the UserMessage sent by this access point that the received receipt or error answers, or null when there
     * is none (e.g. a received pull request, or the UserMessage received in the response to a pull request).
     * <ul>
     *     <li>This access point is the client ({@link MessageUtils#isRequestor} is true): the received message is the
     *     response to a request this access point sent, and the answered UserMessage is the one in that request, read
     *     from the ebMS header of the outgoing request. Example: this access point pushes a UserMessage from TAPAS to an
     *     EO, and the EO returns its signed receipt, or an error, in the HTTP response; the answered UserMessage is the
     *     pushed one.</li>
     *     <li>This access point is the server ({@link MessageUtils#isRequestor} is false): the received message is a
     *     receipt or error sent as a new request, and the answered UserMessage is the one found by its RefToMessageId
     *     when the leg of the signal is resolved. Example: an EO pulls from this access point a UserMessage that TAPAS
     *     sent to the EO, then sends its signed receipt, or an error, for it as a new request; the answered UserMessage
     *     is the pulled one.</li>
     * </ul>
     */
    public UserMessageDTO getAnsweredUserMessage(Message receivedMessage) {
        if (MessageUtils.isRequestor(receivedMessage)) {
            // client: e.g. the receipt of the EO in the HTTP response to the UserMessage pushed from TAPAS
            return getUserMessageOfTheRequest(receivedMessage.getExchange());
        }
        // server: e.g. the receipt the EO sends for a UserMessage from TAPAS it pulled before
        return getUserMessageAnsweredBySignal(receivedMessage.getExchange());
    }

    /**
     * Returns the party that signs a received UserMessage: its sender, the first From PartyId; null when it has none.
     */
    public PartyIdDTO getSignerOfReceivedUserMessage(UserMessageDTO receivedUserMessage) {
        PartyInfoDTO partyInfo = receivedUserMessage.getPartyInfo();
        return partyInfo == null || partyInfo.getFrom() == null ? null : firstPartyId(partyInfo.getFrom().getPartyId());
    }

    /**
     * Returns the party that signs a receipt or error answering a UserMessage this access point sent: the party the
     * UserMessage was sent to, its first To PartyId; null when it has none.
     */
    public PartyIdDTO getSignerOfSignalAnswering(UserMessageDTO answeredUserMessage) {
        PartyInfoDTO partyInfo = answeredUserMessage.getPartyInfo();
        return partyInfo == null || partyInfo.getTo() == null ? null : firstPartyId(partyInfo.getTo().getPartyId());
    }

    /**
     * Returns the PMode service, action and sender party of the UserMessage given to the IAM provider. They are on the
     * exchange when the leg of a received UserMessage, receipt or error is resolved; in the response to a request this
     * access point sent, they are derived from the PMode key of that request.
     */
    public UserMessagePmodeData getUserMessagePmodeData(Exchange exchange) {
        UserMessagePmodeData userMessagePmodeData = (UserMessagePmodeData) exchange.get(USER_MESSAGE_PMODE_DATA);
        if (userMessagePmodeData != null) {
            return userMessagePmodeData;
        }
        String pModeKey = (String) exchange.get(PMODE_KEY_CONTEXT_PROPERTY);
        if (StringUtils.isBlank(pModeKey)) {
            return null;
        }
        MessageExchangeConfiguration config = MessageExchangeConfiguration.fromPmodeKey(pModeKey);
        if (config == null) {
            return null;
        }
        return new UserMessagePmodeData(config.getService(), config.getAction(), config.getSenderParty());
    }

    private static PartyIdDTO firstPartyId(Set<PartyIdDTO> partyIds) {
        return CollectionUtils.isEmpty(partyIds) ? null : partyIds.iterator().next();
    }

    protected UserMessageDTO getUserMessageOfTheRequest(Exchange exchange) {
        Message request = exchange.getOutMessage();
        SOAPMessage requestSoapMessage = request == null ? null : request.getContent(SOAPMessage.class);
        if (requestSoapMessage == null) {
            LOG.warn("The request answered by the received message is not available, no UserMessage given to the IAM provider");
            return null;
        }
        try {
            return ebms3MessagingUserMessageDtoMapper.convertFromEbms3MessagingToUserMessageDto(getEbms3MessagingOfTheRequest(requestSoapMessage));
        } catch (SOAPException | JAXBException | XMLStreamException | TransformerException e) {
            throw new CryptoException("Could not read the ebMS header of the request answered by the received message", e);
        }
    }

    /**
     * Returns the ebMS header kept on the request when it was built; parses it from the SOAP header only for a request
     * built elsewhere.
     */
    protected Ebms3Messaging getEbms3MessagingOfTheRequest(SOAPMessage requestSoapMessage) throws SOAPException, JAXBException, XMLStreamException, TransformerException {
        Ebms3Messaging sentEbms3Messaging = (Ebms3Messaging) requestSoapMessage.getProperty(SENT_EBMS3_MESSAGING);
        if (sentEbms3Messaging != null) {
            return sentEbms3Messaging;
        }
        LOG.debug("The ebMS header of the request answered by the received message was not kept when it was built, parsing it");
        return messageUtil.getMessaging(requestSoapMessage);
    }

    protected UserMessageDTO getUserMessageAnsweredBySignal(Exchange exchange) {
        UserMessage answeredUserMessage = (UserMessage) exchange.get(ANSWERED_USER_MESSAGE);
        if (answeredUserMessage == null) {
            return null;
        }
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.setUserMessage(ebms3Converter.convertToEbms3(answeredUserMessage, null));
        return ebms3MessagingUserMessageDtoMapper.convertFromEbms3MessagingToUserMessageDto(ebms3Messaging);
    }
}
