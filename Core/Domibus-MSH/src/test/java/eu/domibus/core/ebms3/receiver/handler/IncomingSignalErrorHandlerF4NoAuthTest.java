package eu.domibus.core.ebms3.receiver.handler;

import eu.domibus.api.ebms3.model.Ebms3Error;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.splitandjoin.SplitAndJoinService;
import eu.domibus.core.security.AuthorizationServiceImpl;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.soap.SOAPMessage;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for finding F4 at {@link IncomingSignalErrorHandler}: an error about a Split-and-Join source message
 * must be signed by the party the source message was sent to.
 * <p>
 * The handler looks up the referenced sent message by {@code RefToMessageId} and, for a source message, authorizes the
 * sender of the error before it triggers {@code SplitAndJoinService.handleSourceMessageSignalError}. This is a
 * component-level test with mocked collaborators: an error whose signer is not authorized triggers nothing, an error of
 * the recipient triggers the error handling, and an error referencing an ordinary user message triggers nothing either
 * way (control).
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class IncomingSignalErrorHandlerF4NoAuthTest {

    private static final String SOURCE_MESSAGE_ID = "source-message-id";

    private static final String ORDINARY_MESSAGE_ID = "ordinary-message-id";

    @Mock
    protected UserMessageDao userMessageDao;

    @Mock
    protected SplitAndJoinService splitAndJoinService;

    @Mock
    protected MessageUtil messageUtil;

    @Mock
    protected SoapUtil soapUtil;

    @Mock
    protected AuthorizationServiceImpl authorizationServiceImpl;

    @Mock
    protected SecurityProfileProvider securityProfileProvider;

    @InjectMocks
    private IncomingSignalErrorHandler incomingSignalErrorHandler;

    @Mock
    private SecurityProfile securityProfile;

    @Mock
    private SecurityProfileMetadata securityProfileMetadata;

    @BeforeEach
    void securityProfileOfTheSignalIsDetermined() {
        when(securityProfileProvider.determineSecurityProfile(securityProfileMetadata)).thenReturn(securityProfile);
    }

    @Test
    void errorSignalOfAnotherPartyDoesNotTriggerSourceMessageHandling(
            @Mock SOAPMessage request,
            @Mock UserMessage sourceMessage) throws Exception {

        when(sourceMessage.isSourceMessage()).thenReturn(true);
        when(sourceMessage.getMessageId()).thenReturn(SOURCE_MESSAGE_ID);
        when(userMessageDao.findByMessageId(SOURCE_MESSAGE_ID, MSHRole.SENDING)).thenReturn(sourceMessage);
        EbMS3Exception notTheRecipient = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("A0001:Authorization to access the targeted application refused")
                .build();
        doThrow(notTheRecipient).when(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, sourceMessage, securityProfile);

        EbMS3Exception thrown = assertThrows(EbMS3Exception.class,
                () -> incomingSignalErrorHandler.processMessage(request, errorSignalReferencing(SOURCE_MESSAGE_ID)),
                "F4: an error signed by a party other than the one the source message was sent to must be rejected");

        assertSame(notTheRecipient, thrown);
        verify(splitAndJoinService, never()).handleSourceMessageSignalError(any());
    }

    @Test
    void errorSignalOfTheRecipientTriggersSourceMessageHandling(
            @Mock SOAPMessage request,
            @Mock UserMessage sourceMessage) throws Exception {

        when(sourceMessage.isSourceMessage()).thenReturn(true);
        when(sourceMessage.getMessageId()).thenReturn(SOURCE_MESSAGE_ID);
        when(userMessageDao.findByMessageId(SOURCE_MESSAGE_ID, MSHRole.SENDING)).thenReturn(sourceMessage);

        incomingSignalErrorHandler.processMessage(request, errorSignalReferencing(SOURCE_MESSAGE_ID));

        InOrder inOrder = inOrder(authorizationServiceImpl, splitAndJoinService);
        inOrder.verify(authorizationServiceImpl).authorizeAsynchronousSignalSender(request, sourceMessage, securityProfile);
        inOrder.verify(splitAndJoinService, times(1)).handleSourceMessageSignalError(eq(SOURCE_MESSAGE_ID));
    }

    @Test
    void control_errorSignalReferencingAnOrdinaryUserMessageTriggersNothing(
            @Mock SOAPMessage request,
            @Mock UserMessage ordinaryMessage) throws Exception {

        when(ordinaryMessage.isSourceMessage()).thenReturn(false);
        when(ordinaryMessage.getMessageId()).thenReturn(ORDINARY_MESSAGE_ID);
        when(userMessageDao.findByMessageId(ORDINARY_MESSAGE_ID, MSHRole.SENDING)).thenReturn(ordinaryMessage);

        incomingSignalErrorHandler.processMessage(request, errorSignalReferencing(ORDINARY_MESSAGE_ID));

        // nothing is done on an error about an ordinary user message, so there is nothing to authorize
        verify(splitAndJoinService, never()).handleSourceMessageSignalError(any());
    }

    private Ebms3MessagingWithSecurityProfileMetadata errorSignalReferencing(String refToMessageId) {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setRefToMessageId(refToMessageId);

        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);
        signalMessage.getError().add(new Ebms3Error());

        Ebms3Messaging messaging = new Ebms3Messaging();
        messaging.setSignalMessage(signalMessage);

        return new Ebms3MessagingWithSecurityProfileMetadata(messaging, securityProfileMetadata);
    }
}
