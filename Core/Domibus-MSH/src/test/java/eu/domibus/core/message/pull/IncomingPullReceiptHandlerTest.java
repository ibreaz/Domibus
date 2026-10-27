package eu.domibus.core.message.pull;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageState;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.core.message.reliability.ReliabilityMatcher;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.xml.soap.SOAPMessage;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IncomingPullReceiptHandlerTest {

    private static final String MESSAGE_ID = "messageId";
    private static final long MESSAGE_ENTITY_ID = 123L;

    @Mock
    private ReliabilityChecker reliabilityChecker;
    @Mock
    private ReliabilityMatcher pullReceiptMatcher;
    @Mock
    private PullMessageService pullMessageService;
    @Mock
    private EbMS3MessageBuilder messageBuilder;
    @Mock
    private ResponseHandler responseHandler;
    @Mock
    private PModeProvider pModeProvider;
    @Mock
    private UserMessageDao userMessageDao;
    @Mock
    private SoapUtil soapUtil;
    @Mock
    private PartInfoDao partInfoDao;
    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;
    @Mock
    private SOAPMessage request;
    @Mock
    private SOAPMessage originalMessage;
    @Mock
    private UserMessageLog userMessageLog;
    @Mock
    private MessagingLock lock;
    @Mock
    private MessageExchangeConfiguration exchangeConfiguration;

    @Spy
    @InjectMocks
    private IncomingPullReceiptHandler handler;

    private final UserMessage userMessage = new UserMessage();
    private final LegConfiguration legConfiguration = new LegConfiguration();
    private final ResponseResult responseResult = new ResponseResult(ResponseHandler.ResponseStatus.OK, null);

    @ParameterizedTest(name = "{0} duplicate receipt is accepted after rollback")
    @CsvSource({"Oracle,23000,1", "MySQL,23000,1062", "H2,23505,23505"})
    void duplicateConstraintWithStoredReceipt(String database, String sqlState, int errorCode) throws EbMS3Exception {
        RuntimeException failure = prepareReceiptInsertFailure(sqlState, errorCode);
        when(pullMessageService.hasReceipt(MESSAGE_ENTITY_ID)).thenReturn(true);

        DuplicateIncomingPullReceiptException result = assertThrows(DuplicateIncomingPullReceiptException.class,
                () -> handler.handlePullRequestReceipt(request, MESSAGE_ID, userMessageLog, userMessage));

        assertSame(failure, result.getCause());
        assertEquals(MESSAGE_ENTITY_ID, result.getUserMessageEntityId());
        assertEquals(MESSAGE_ID, result.getMessageId());
        verify(pullMessageService, never()).releaseLockAfterReceipt(any());
    }

    @ParameterizedTest(name = "{0} constraint failure is propagated")
    @CsvSource({"Oracle foreign key,23000,2291", "MySQL foreign key,23000,1452",
            "H2 foreign key,23506,23506", "H2 check constraint,23513,23513"})
    void nonUniqueConstraintIsNotAccepted(String constraint, String sqlState, int errorCode) throws EbMS3Exception {
        RuntimeException failure = prepareReceiptInsertFailure(sqlState, errorCode);

        RuntimeException result = assertThrows(RuntimeException.class,
                () -> handler.handlePullRequestReceipt(request, MESSAGE_ID, userMessageLog, userMessage));

        assertSame(failure, result);
        verify(pullMessageService, never()).hasReceipt(anyLong());
        verify(pullMessageService, never()).releaseLockAfterReceipt(any());
    }

    @Test
    void uniqueConstraintWithoutStoredReceiptIsNotAccepted() throws EbMS3Exception {
        RuntimeException failure = prepareReceiptInsertFailure("23000", 1062);
        when(pullMessageService.hasReceipt(MESSAGE_ENTITY_ID)).thenReturn(false);

        RuntimeException result = assertThrows(RuntimeException.class,
                () -> handler.handlePullRequestReceipt(request, MESSAGE_ID, userMessageLog, userMessage));

        assertSame(failure, result);
        verify(pullMessageService).hasReceipt(MESSAGE_ENTITY_ID);
        verify(pullMessageService, never()).releaseLockAfterReceipt(any());
    }

    @Test
    void acknowledgedMessageWithStoredReceiptIsAccepted() {
        userMessage.setEntityId(MESSAGE_ENTITY_ID);
        when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.ACKNOWLEDGED);
        when(pullMessageService.hasReceipt(MESSAGE_ENTITY_ID)).thenReturn(true);

        assertNull(handler.handlePullRequestReceipt(request, MESSAGE_ID, userMessageLog, userMessage));

        verify(pullMessageService).hasReceipt(MESSAGE_ENTITY_ID);
        verifyNoMoreInteractions(pullMessageService);
        verifyNoInteractions(reliabilityChecker, responseHandler, pModeProvider, messageBuilder);
    }

    private RuntimeException prepareReceiptInsertFailure(String sqlState, int errorCode) throws EbMS3Exception {
        userMessage.setEntityId(MESSAGE_ENTITY_ID);
        when(userMessageLog.getMessageStatus()).thenReturn(MessageStatus.WAITING_FOR_RECEIPT);
        when(pullMessageService.getLock(MESSAGE_ID)).thenReturn(lock);
        when(lock.getMessageState()).thenReturn(MessageState.WAITING);
        when(pModeProvider.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PULL))
                .thenReturn(exchangeConfiguration);
        when(exchangeConfiguration.getLeg()).thenReturn("leg");
        when(pModeProvider.getLegConfigurationByName("leg")).thenReturn(legConfiguration);
        doReturn(originalMessage).when(handler).getSoapMessage(MESSAGE_ID, legConfiguration, userMessage);
        when(responseHandler.verifyResponse(request, MESSAGE_ID)).thenReturn(responseResult);
        when(reliabilityChecker.check(originalMessage, request, responseResult, legConfiguration.getReliability(), pullReceiptMatcher))
                .thenReturn(ReliabilityChecker.CheckResult.OK);

        ConstraintViolationException constraintViolation = new ConstraintViolationException("Constraint violation",
                new SQLException("Database constraint violation", sqlState, errorCode), "receipt_constraint");
        RuntimeException failure = new IllegalStateException("Could not persist receipt", constraintViolation);
        when(pullMessageService.updatePullMessageAfterIncomingReceipt(ReliabilityChecker.CheckResult.OK,
                ResponseHandler.ResponseStatus.OK, responseResult, request, userMessageLog, legConfiguration, userMessage))
                .thenThrow(failure);
        return failure;
    }
}
