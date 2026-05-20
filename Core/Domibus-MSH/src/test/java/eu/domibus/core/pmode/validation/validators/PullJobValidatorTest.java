package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.pmode.validation.PModeValidationHelperImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_PULL_CRON;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 5.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class PullJobValidatorTest extends AbstractValidatorTest {

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;


    @Test
    void validate() throws Exception {
        PullJobValidator validator = new PullJobValidator(new PModeValidationHelperImpl(), domibusPropertyProvider);
        when(domibusPropertyProvider.getProperty(DOMIBUS_MSH_PULL_CRON)).thenReturn("0 */10 * * * ?");

        Configuration configuration = newConfiguration("PullJobConfiguration.json");
        final List<ValidationIssue> results = validator.validate(configuration);
        assertEquals(1, results.size());
        assertEquals("Legs [leg2] retryTimeout [5 min] is inferior to Pull cron job interval [domibus.msh.pull.cron]: [10 min]", results.get(0).getMessage());
    }
}
