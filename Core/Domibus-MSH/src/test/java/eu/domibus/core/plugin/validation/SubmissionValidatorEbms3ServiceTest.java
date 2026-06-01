package eu.domibus.core.plugin.validation;

import eu.domibus.api.model.UserMessage;
import eu.domibus.core.plugin.transformer.SubmissionAS4Transformer;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.validation.SubmissionValidationException;
import eu.domibus.plugin.validation.SubmissionValidator;
import eu.domibus.plugin.validation.SubmissionValidatorList;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */

@ExtendWith(MockitoExtension.class)
class SubmissionValidatorEbms3ServiceTest {


    @InjectMocks
    SubmissionValidatorService submissionValidatorService;

    @Mock
    SubmissionValidatorListProvider submissionValidatorListProvider;

    @Mock
    SubmissionAS4Transformer submissionAS4Transformer;

    @Test
    void testValidateSubmissionWhenFirstValidatorThrowsException() {
        final Submission submission = mock(Submission.class);
        final UserMessage userMessage = mock(UserMessage.class);
        final SubmissionValidatorList submissionValidatorList = mock(SubmissionValidatorList.class);
        final SubmissionValidator validator1 = mock(SubmissionValidator.class);
        final SubmissionValidator validator2 = mock(SubmissionValidator.class);
        final String backendName = "customPlugin";

        when(submissionAS4Transformer.transformFromMessaging(userMessage, null)).thenReturn(submission);
        when(submissionValidatorListProvider.getSubmissionValidatorList(backendName)).thenReturn(submissionValidatorList);
        when(submissionValidatorList.getSubmissionValidators()).thenReturn(java.util.Arrays.asList(validator1, validator2));
        doThrow(new SubmissionValidationException("Exception in the validator1")).when(validator1).validate(submission);

        Assertions.assertThrows(SubmissionValidationException.class,
                () -> submissionValidatorService.validateSubmission(userMessage, null, backendName));

        verify(submissionAS4Transformer).transformFromMessaging(userMessage, null);
        verify(submissionValidatorListProvider).getSubmissionValidatorList(backendName);
        verify(submissionValidatorList).getSubmissionValidators();
        verify(validator1).validate(submission);
        verify(validator2, never()).validate(submission);
    }

    @Test
    public void testValidateSubmissionWithAllValidatorsCalled() {
        final Submission submission = mock(Submission.class);
        final UserMessage userMessage = mock(UserMessage.class);
        final SubmissionValidatorList submissionValidatorList = mock(SubmissionValidatorList.class);
        final SubmissionValidator validator1 = mock(SubmissionValidator.class);
        final SubmissionValidator validator2 = mock(SubmissionValidator.class);
        final String backendName = "customPlugin";

        when(submissionAS4Transformer.transformFromMessaging(userMessage, null)).thenReturn(submission);
        when(submissionValidatorListProvider.getSubmissionValidatorList(backendName)).thenReturn(submissionValidatorList);
        when(submissionValidatorList.getSubmissionValidators()).thenReturn(java.util.Arrays.asList(validator1, validator2));

        submissionValidatorService.validateSubmission(userMessage, null, backendName);

        verify(submissionAS4Transformer).transformFromMessaging(userMessage, null);
        verify(submissionValidatorListProvider).getSubmissionValidatorList(backendName);
        verify(submissionValidatorList).getSubmissionValidators();
        verify(validator1, times(1)).validate(submission);
        verify(validator2, times(1)).validate(submission);
    }

    @Test
    void testValidateSubmission_noValidator() {
        final UserMessage userMessage = mock(UserMessage.class);
        final String backendName = "customPlugin";

        when(submissionValidatorListProvider.getSubmissionValidatorList(backendName)).thenReturn(null);

        submissionValidatorService.validateSubmission(userMessage, null, backendName);

        verify(submissionValidatorListProvider).getSubmissionValidatorList(backendName);
        verify(submissionAS4Transformer, never()).transformFromMessaging(any(), any());
    }
}
