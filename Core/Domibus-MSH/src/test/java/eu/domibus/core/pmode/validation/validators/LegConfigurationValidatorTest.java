package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.BusinessProcesses;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Service;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.List;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LegConfigurationValidatorTest {

    @InjectMocks
    LegConfigurationValidator legValidator;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_validate(final @Mock Configuration configuration, final @Mock BusinessProcesses businessProcesses) {

        final String legConfigurationName = "testConfiguration";
        final LegConfiguration legConfiguration = new LegConfiguration();
        final Service service = new Service();
        service.setName("testService");
        service.setValue("testServiceValue");
        legConfiguration.setName(legConfigurationName);
        legConfiguration.setService(service);
        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getLegConfigurations()).thenReturn(Collections.singleton(legConfiguration));
        when(pModeValidationHelper.createValidationIssue(anyString(), anyString(), anyString())).thenReturn(new ValidationIssue("of leg configuration [" + legConfigurationName + "] not found in business process", ValidationIssue.Level.ERROR));

        //tested method
        final List<ValidationIssue> results = legValidator.validate(configuration);
        verify(pModeValidationHelper).createValidationIssue("Action [%s] of leg configuration [%s] not found in business process actions.", null, legConfigurationName);
        verify(pModeValidationHelper).createValidationIssue("Security [%s] of leg configuration [%s] not found in business process securities.", null, legConfigurationName);
        verify(pModeValidationHelper).createValidationIssue("DefaultMpc [%s] of leg configuration [%s] not found in business process mpc.", null, legConfigurationName);
        verify(pModeValidationHelper).createValidationIssue("ReceptionAwareness [%s] of leg configuration [%s] not found in business process as4 awarness.", null, legConfigurationName);
        verify(pModeValidationHelper).createValidationIssue("Reliability [%s] of leg configuration [%s] not found in business process as4 reliability.", null, legConfigurationName);
        verify(pModeValidationHelper).createValidationIssue("ErrorHandling [%s] of leg configuration [%s] not found in business process error handlings.", null, legConfigurationName);

        Assertions.assertNotNull(results);
        Assertions.assertTrue(results.size() == 6);
    }

}
