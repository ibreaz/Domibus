package eu.domibus.core.pmode.validation;

import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.pmode.validation.validators.LegConfigurationValidator;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PModeValidationServiceImplTest {

    PModeValidationServiceImpl pModeValidationService;

    List<PModeValidator> pModeValidatorList = new ArrayList<>();

    @Mock
    LegConfigurationValidator legConfigurationValidator;

    @BeforeEach
    public void init() {
        pModeValidationService = new PModeValidationServiceImpl();
        pModeValidatorList.add(legConfigurationValidator);
        ReflectionTestUtils.setField(pModeValidationService, "pModeValidatorList", pModeValidatorList);
    }

    @Test
    public void validate_Disabled(@Mock Configuration configuration) {

        List<ValidationIssue> issues = pModeValidationService.validate(configuration);
        verify(legConfigurationValidator).validate(configuration);

        Assertions.assertEquals(0, issues.size());
    }

    @Test
    void validate_Error(@Mock Configuration configuration) {

        ValidationIssue issue = new ValidationIssue();
        issue.setLevel(ValidationIssue.Level.ERROR);
        issue.setMessage("Leg configuration is wrong");
        when(legConfigurationValidator.validate(configuration)).thenReturn(Collections.singletonList(issue));

        Assertions.assertThrows(PModeValidationException.class, () -> pModeValidationService.validate(configuration));
        verify(legConfigurationValidator).validate(configuration);
        verify(configuration).preparePersist();
    }


}
