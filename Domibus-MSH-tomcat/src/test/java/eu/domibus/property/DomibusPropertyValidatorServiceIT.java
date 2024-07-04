package eu.domibus.property;

/**
 * @author Ionut Breaz
 * @since 5.1.5
 */

import eu.domibus.AbstractIT;
import org.junit.Assert;
import org.junit.Test;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import eu.domibus.core.property.DomibusPropertyValidatorService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.DomibusPropertyException;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

public class DomibusPropertyValidatorServiceIT extends AbstractIT {

    @Autowired
    DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    DomibusPropertyValidatorService domibusPropertyValidatorService;

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyValidatorServiceIT.class);

    @Test
    public void testDomibusPropertyExceptionIsRaised() {
        DomibusPropertyException exception = Assert.assertThrows(DomibusPropertyException.class,
                () -> callPasswordPropertiesValidation(true));
        Assert.assertTrue(exception.getMessage().contains("all password properties must match"));
    }

    @Test
    public void testDomibusPropertyExceptionIsNotRaised() {
         callPasswordPropertiesValidation(false);
    }

    private void callPasswordPropertiesValidation(boolean enforcePasswordPolicy) {
        String enforcePreviousPropValue = domibusPropertyProvider.getProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE);

        try {
            domibusPropertyProvider.setProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE, String.valueOf(enforcePasswordPolicy));
            domibusPropertyValidatorService.validatePropertiesPasswordPolicy();
        }
        finally {
            domibusPropertyProvider.setProperty(DOMIBUS_PROPERTIES_PASSWORD_POLICY_ENFORCE, enforcePreviousPropValue);
        }
    }
}
