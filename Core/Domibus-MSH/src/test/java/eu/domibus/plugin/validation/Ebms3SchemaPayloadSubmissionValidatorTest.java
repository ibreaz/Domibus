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
import org.springframework.core.io.Resource;

import jakarta.xml.bind.JAXBContext;
import java.util.HashSet;
import java.util.Set;

import static org.mockito.Mockito.*;

/**
 * Created by baciuco on 08/08/2016.
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class Ebms3SchemaPayloadSubmissionValidatorTest {

    @Mock
    JAXBContext jaxbContext;

    @Mock
    Resource schema;

    @InjectMocks
    SchemaPayloadSubmissionValidator schemaPayloadSubmissionValidator;

    @Test
    public void testValidateWithNoPayloads(@Mock final Submission submission) throws Exception {
        when(submission.getPayloads()).thenReturn(null);
        schemaPayloadSubmissionValidator.validate(submission);
        verify(schema, never()).getInputStream();
    }

    @Test
    void testValidateWhenExceptionIsThrown(@Mock final Submission submission,
            @Mock final Submission.Payload payload1) throws Exception {
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(payload1);
        when(submission.getPayloads()).thenReturn(payloads);
        when(schema.getInputStream()).thenThrow(new NullPointerException());
        Assertions.assertThrows(SubmissionValidationException.class,
                () -> schemaPayloadSubmissionValidator.validate(submission));

    }

    @Test
    void testValidateWhenExceptionIsThrown2(@Mock final Submission submission,
            @Mock final Submission.Payload payload1) throws Exception {
        Set<Submission.Payload> payloads = new HashSet<>();
        payloads.add(payload1);
        when(submission.getPayloads()).thenReturn(payloads);
        when(schema.getInputStream()).thenThrow(new SubmissionValidationException());
        Assertions.assertThrows(SubmissionValidationException.class,
                () -> schemaPayloadSubmissionValidator.validate(submission));

    }
}
