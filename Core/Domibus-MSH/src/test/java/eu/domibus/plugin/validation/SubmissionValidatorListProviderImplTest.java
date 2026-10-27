package eu.domibus.plugin.validation;

import eu.domibus.core.plugin.validation.SubmissionValidatorListProviderImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import static org.mockito.Mockito.*;

/**
 * Created by baciuco on 08/08/2016.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SubmissionValidatorListProviderImplTest {

    @Mock
    ApplicationContext applicationContext;

    @InjectMocks
    SubmissionValidatorListProviderImpl submissionValidatorListProvider;

    @Test
    public void testGetSubmissionValidatorListWithOneBeanFound() throws Exception {
        when(applicationContext.getBeanNamesForType(SubmissionValidatorList.class))
                .thenReturn(new String[]{"customPluginValidatorList"});

        submissionValidatorListProvider.getSubmissionValidatorList("customPlugin");

        verify(applicationContext).getBean("customPluginValidatorList", SubmissionValidatorList.class);
    }

    @Test
    public void testGetSubmissionValidatorListWithNoBeanFound() throws Exception {
        when(applicationContext.getBeanNamesForType(SubmissionValidatorList.class))
                .thenReturn(new String[]{"customPluginValidatorList"});

        SubmissionValidatorList noPlugin = submissionValidatorListProvider.getSubmissionValidatorList("noPlugin");
        Assertions.assertNull(noPlugin);
        verify(applicationContext, never()).getBean(anyString(), eq(SubmissionValidatorList.class));
    }
}
