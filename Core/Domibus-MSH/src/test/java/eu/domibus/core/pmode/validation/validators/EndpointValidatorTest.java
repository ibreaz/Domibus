package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel, Soumya Chandran
 * @since 4.2
 * <p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class EndpointValidatorTest extends AbstractValidatorTest {

    @InjectMocks
    EndpointValidator validator;

    @Mock
    BusinessProcessValidator businessProcessValidator;

    @Test
    public void validate() throws Exception {
        Configuration configuration = newConfiguration("TestConfiguration.json");
        final List<ValidationIssue> issues = validator.validate(configuration);
        assertTrue(issues.size() == 1);
        assertThat(issues.get(0).getMessage(), is("Party [party2] should not have an empty endpoint."));
        verify(businessProcessValidator, times(2)).validateForbiddenCharacters(eq(issues), anyString(), anyString());
    }

}
