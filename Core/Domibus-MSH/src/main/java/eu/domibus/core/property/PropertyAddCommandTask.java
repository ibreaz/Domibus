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
 * @author Ion Perpegel
 * @since 5.2
 */
@Service
public class PropertyAddCommandTask implements CommandTask {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertyAddCommandTask.class);

    private final PropertyChangeManager propertyChangeManager;
    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;
    private final PropertyCommandHelper propertyCommandHelper;
    private final DomainContextProvider domainContextProvider;

    public PropertyAddCommandTask(PropertyChangeManager propertyChangeManager,
                                  GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                  PropertyCommandHelper propertyCommandHelper,
                                  DomainContextProvider domainContextProvider) {
        this.propertyChangeManager = propertyChangeManager;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.propertyCommandHelper = propertyCommandHelper;
        this.domainContextProvider = domainContextProvider;
    }

    @Override
    public boolean canHandle(String command) {
        return StringUtils.equalsIgnoreCase(Command.DOMIBUS_PROPERTY_ADD, command);
    }

    @Override
    public void execute(Map<String, String> properties) {
        LOG.debug("Property addition command");

        final String propName = properties.get(CommandProperty.PROPERTY_NAME);
        final String propVal = propertyCommandHelper.getPropertyValue(properties);
        final String valueForLog = propertyCommandHelper.getPropertyValueForLog(propName, propVal);

        Domain domain = domainContextProvider.getCurrentDomainSafely();
        LOG.trace("Adding property [{}] on domain [{}], no broadcast", propName, domain);
        globalPropertyMetadataManager.materializeComposableChildrenForProperty(propName);
        propertyChangeManager.createPropertyValue(domain, propName, propVal, false);
        LOG.info("Property [{}] added with value [{}]", propName, valueForLog);
    }
}
