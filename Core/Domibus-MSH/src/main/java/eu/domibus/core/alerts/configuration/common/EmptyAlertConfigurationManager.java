package eu.domibus.core.alerts.configuration.common;

import eu.domibus.core.alerts.model.common.AlertType;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Empty alert configuration manager used as a Null Object for alerts without a dedicated manager or configuration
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
