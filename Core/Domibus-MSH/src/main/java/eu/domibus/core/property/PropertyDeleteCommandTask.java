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
public class PropertyDeleteCommandTask implements CommandTask {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertyDeleteCommandTask.class);

    private final PropertyChangeManager propertyChangeManager;
    private final GlobalPropertyMetadataManager globalPropertyMetadataManager;
    protected final DomainContextProvider domainContextProvider;

    public PropertyDeleteCommandTask(PropertyChangeManager propertyChangeManager,
                                     GlobalPropertyMetadataManager globalPropertyMetadataManager,
                                     DomainContextProvider domainContextProvider) {
        this.propertyChangeManager = propertyChangeManager;
        this.globalPropertyMetadataManager = globalPropertyMetadataManager;
        this.domainContextProvider = domainContextProvider;
    }

    @Override
    public boolean canHandle(String command) {
        return StringUtils.equalsIgnoreCase(Command.DOMIBUS_PROPERTY_DELETE, command);
    }

    @Override
    public void execute(Map<String, String> properties) {
        LOG.debug("Property deletion command");

        final String propName = properties.get(CommandProperty.PROPERTY_NAME);
        Domain domain = domainContextProvider.getCurrentDomainSafely();
        LOG.trace("Deleting property [{}] on domain [{}], no broadcast", propName, domain);
        propertyChangeManager.deletePropertyValue(domain, propName, false);
        globalPropertyMetadataManager.removeComposableChildrenForProperty(propName);
        LOG.info("Property [{}] deleted on domain [{}]", propName, domain);
    }
}
