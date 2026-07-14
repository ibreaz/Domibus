package eu.domibus.core.message.signal;

import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.model.SignalMessage;
import eu.domibus.api.model.SignalMessageLog;
import eu.domibus.core.message.MessageStatusDao;
import eu.domibus.core.message.dictionary.MshRoleDao;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.stream.Stream;

import static org.mockito.Mockito.verify;

/**
 * @author Tiago Miguel
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@SuppressWarnings("DataFlowIssue")
class SignalMessageLogDefaultServiceTest {

    @InjectMocks
    SignalMessageLogDefaultService signalMessageLogDefaultService;

    @Mock
    SignalMessageLogDao signalMessageLogDao;

    @Mock
    MessageStatusDao messageStatusDao;

    @Mock
    MshRoleDao mshRoleDao;

    static Stream<Arguments> testSave() {
        return Stream.of(
                Arguments.of("service", "action"),
                Arguments.of(Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION)
        );
    }

    @ParameterizedTest(name = "[{index}] {0} - {1}")
    @MethodSource
    void testSave(String userMessageService, String userMessageAction) {
        final String messageId = "1";
        final String signalMessageId = "signal-" + messageId;
        SignalMessage signalMessage = new SignalMessage();
        signalMessage.setSignalMessageId(signalMessageId);
        signalMessage.setRefToMessageId(messageId);
        signalMessageLogDefaultService.save(signalMessage, userMessageService, userMessageAction);

        ArgumentCaptor<SignalMessageLog> signalMessageLogCaptor = ArgumentCaptor.forClass(SignalMessageLog.class);
        verify(signalMessageLogDao).create(signalMessageLogCaptor.capture());
        SignalMessageLog signalMessageLog = signalMessageLogCaptor.getValue();
        Assertions.assertEquals(signalMessageId, signalMessageLog.getSignalMessage().getSignalMessageId());
        Assertions.assertEquals(messageId, signalMessageLog.getSignalMessage().getRefToMessageId());
    }
}
