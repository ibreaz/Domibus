package eu.domibus.plugin.validation;

import eu.domibus.plugin.Submission;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashSet;
import java.util.Set;

import static org.mockito.Mockito.when;

/**
 * Created by baciuco on 08/08/2016.
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class OnePayloadSubmissionValidatorTest {

    @Mock
    SubmissionValidator payloadsRequiredSubmissionValidator;

    @InjectMocks
    OnePayloadSubmissionValidator onePayloadSubmissionValidator;

    @Test
    public void testValidateWithOnePayload(@Mock final Submission submission,
            @Mock final Submission.Payload payload1) {
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(payload1);
        when(submission.getPayloads()).thenReturn(payloads);
        onePayloadSubmissionValidator.validate(submission);
    }

    @Test
    void testValidateWithNoPayloads(@Mock final Submission submission,
            @Mock final Submission.Payload payload1,
            @Mock final Submission.Payload payload2) {
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(payload1);
        payloads.add(payload2);
        when(submission.getPayloads()).thenReturn(payloads);
        Assertions.assertThrows(SubmissionValidationException.class, () -> onePayloadSubmissionValidator.validate(submission));
    }

}
