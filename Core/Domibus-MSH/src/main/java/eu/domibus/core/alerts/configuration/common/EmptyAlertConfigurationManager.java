package eu.domibus.core.alerts.configuration.common;

import eu.domibus.core.alerts.model.common.AlertType;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Null Object implementation of {@link AlertConfigurationManager} for alert types that do not define
 * a custom configuration manager class or core configuration properties (e.g. {@link AlertType#PLUGIN},
 * where alert parameters like level and active status are provided dynamically on the event itself).
 * <p>
 * Unlike {@link eu.domibus.core.alerts.configuration.generic.DefaultAlertConfigurationManager}, which reads
 * {@code <prefix>.active} and {@code <prefix>.level} properties, this manager always yields an inactive,
 * empty configuration to safely prevent {@link NullPointerException}s without requiring property definitions.
 * <p>
 * This also acts as a forward-looking safeguard: if a new alert type is introduced in the future without a
 * dedicated manager or configuration property, callers will safely receive an inactive configuration rather
 * than throwing an NPE.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Component
@Scope(BeanDefinition.SCOPE_PROTOTYPE)
public class EmptyAlertConfigurationManager implements AlertConfigurationManager {

    private final AlertType alertType;

    public EmptyAlertConfigurationManager(AlertType alertType) {
        this.alertType = alertType;
    }

    @Override
    public AlertType getAlertType() {
        return alertType;
    }

    @Override
    public AlertModuleConfiguration getConfiguration() {
        return new AlertModuleConfigurationBase(alertType);
    }

    @Override
    public void reset() {
    }
}
