package eu.domibus.core.property;

import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.rest.validators.DomibusPropertyValueValidator;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PROPERTY_LENGTH_MAX;

/**
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class DomibusPropertyWriteValidator {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(DomibusPropertyWriteValidator.class);

    private final DomibusPropertyProvider domibusPropertyProvider;
    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;
    private final DomibusPropertyValueValidator domibusPropertyValueValidator;

    public DomibusPropertyWriteValidator(@Lazy DomibusPropertyProvider domibusPropertyProvider,
                                         GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                         @Lazy DomibusPropertyValueValidator domibusPropertyValueValidator) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.domibusPropertyValueValidator = domibusPropertyValueValidator;
    }

    public DomibusPropertyMetadata validatePropertyWrite(String propertyName, String propertyValue) {
        DomibusPropertyMetadata propMeta = getPropertyMetadata(propertyName);
        validatePropertyWrite(propertyName, propertyValue, propMeta);

        return propMeta;
    }

    public void validatePropertyWrite(String propertyName, String propertyValue, DomibusPropertyMetadata propMeta) {
        validatePropertyMetadata(propertyName, propMeta);
        validatePropertyLength(propertyName, propertyValue);
        validatePropertyValue(propertyValue, propMeta);
        validateNumericPropertyMinAndMaxValue(propertyValue, propMeta);
    }

    protected DomibusPropertyMetadata getPropertyMetadata(String propertyName) {
        if (!globalPropertyMetadataManager.hasKnownProperty(propertyName)) {
            return null;
        }
        return globalPropertyMetadataManager.getPropertyMetadata(propertyName);
    }

    protected void validatePropertyMetadata(String propertyName, DomibusPropertyMetadata propMeta) {
        if (propMeta == null) {
            throw new DomibusPropertyException("Cannot set property [" + propertyName + "] because it does not exist.");
        }

        if (!propMeta.isWritable()) {
            throw new DomibusPropertyException("Cannot set property [" + propertyName + "] because it is not writable.");
        }

        if (StringUtils.equals(propMeta.getName(), propertyName) && propMeta.isComposable()) {
            throw new DomibusPropertyException("Cannot set composable property [" + propertyName + "] directly. You can only set its nested properties.");
        }
    }

    protected void validatePropertyValue(String propertyValue, DomibusPropertyMetadata propMeta) {
        DomibusProperty prop = new DomibusProperty();
        prop.setMetadata(propMeta);
        prop.setValue(propertyValue);
        prop.setUsedValue(propertyValue);
        domibusPropertyValueValidator.validate(prop);
    }

    protected void validatePropertyLength(String propertyName, String propertyValue) {
        if (StringUtils.equals(propertyName, DOMIBUS_PROPERTY_LENGTH_MAX)) {
            LOG.trace("Validated property is [{}], exiting.", propertyName);
            return;
        }
        if (propertyValue == null) {
            LOG.debug("Validated property value [{}] is null, exiting.", propertyName);
            return;
        }
        Integer maxLength = domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROPERTY_LENGTH_MAX);
        if (maxLength <= 0) {
            LOG.debug("Property max length value is [{}] not positive; skipping property length validation.", maxLength);
            return;
        }

        if (propertyValue.length() > maxLength) {
            throw new DomibusPropertyException("Invalid property value [" + propertyValue + "] for property [" + propertyName + "]. Maximum accepted length is: " + maxLength);
        }
    }

    protected void validateNumericPropertyMinAndMaxValue(String propertyValue, DomibusPropertyMetadata propMeta) {
        if (!propMeta.getTypeAsEnum().isNumeric()) {
            LOG.debug("Validated property value [{}] is not the type of numeric, positive integer and positive decimal, exiting.", propertyValue);
            return;
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.NUMERIC) {
            validateNumericPropertyValueRange(propertyValue);
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.POSITIVE_INTEGER) {
            validatePositiveIntegerMaxValue(propertyValue);
        }
        if (propMeta.getTypeAsEnum() == DomibusPropertyMetadata.Type.POSITIVE_DECIMAL) {
            validatePositiveDecimalMaxValue(propertyValue);
        }
    }

    protected void validateNumericPropertyValueRange(String propertyValue) {
        BigDecimal propVal = new BigDecimal(propertyValue);

        if ((propVal.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) < 0) || (propVal.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0)) {
            throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is not in the long value range", propertyValue));
        }
    }

    protected void validatePositiveIntegerMaxValue(String propertyValue) {
        if (new BigInteger(propertyValue).compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum integer value allowed", propertyValue));
        }
    }

    protected void validatePositiveDecimalMaxValue(String propertyValue) {
        String[] values = propertyValue.split("\\.");
        if (values.length > 1) {
            if (new BigInteger(values[0]).compareTo(BigInteger.valueOf(Integer.MAX_VALUE - 1L)) > 0) {
                throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum decimal value allowed", propertyValue));
            }
            return;
        }
        if (new BigInteger(values[0]).compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) > 0) {
            throw new DomibusPropertyException(String.format("Invalid property value. The value [%s] is greater than the maximum decimal value allowed", propertyValue));
        }
    }
}
