package eu.domibus.core.property;

import eu.domibus.api.cluster.Command;
import eu.domibus.api.cluster.CommandProperty;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.clustering.CommandTask;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@Service
public class PropertyChangeCommandTask implements CommandTask {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(PropertyChangeCommandTask.class);

    private final DomibusPropertyManagerImpl domibusPropertyProvider;
    private final DomainContextProvider domainContextProvider;
    private final PropertyCommandHelper propertyCommandHelper;

    public PropertyChangeCommandTask(DomibusPropertyManagerImpl domibusPropertyProvider,
                                     DomainContextProvider domainContextProvider,
                                     PropertyCommandHelper propertyCommandHelper) {
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.propertyCommandHelper = propertyCommandHelper;
    }

    @Override
    public boolean canHandle(String command) {
        return StringUtils.equalsIgnoreCase(Command.DOMIBUS_PROPERTY_CHANGE, command);
    }

    @Override
    public void execute(Map<String, String> properties) {
        LOGGER.debug("Property value change command");

        final String propName = properties.get(CommandProperty.PROPERTY_NAME);
        final String propVal = propertyCommandHelper.getPropertyValue(properties);
        final String valueForLog = propertyCommandHelper.getPropertyValueForLog(propName, propVal);

        Domain domain = domainContextProvider.getCurrentDomainSafely();
        LOGGER.trace("Updating the value of [{}] property on domain [{}], no broadcast", propName, domain);
        // Super commands have a null domain context; the explicit-domain update API rejects null.
        domibusPropertyProvider.setProperty(propName, propVal, false);
        LOGGER.info("Property [{}] updated to [{}]", propName, valueForLog);
    }
}
