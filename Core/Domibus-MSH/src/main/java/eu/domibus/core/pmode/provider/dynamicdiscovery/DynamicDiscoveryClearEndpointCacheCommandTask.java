package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.Command;
import eu.domibus.core.clustering.CommandTask;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Clears local endpoint metadata on a peer without rebroadcasting the command. */
@Service
public class DynamicDiscoveryClearEndpointCacheCommandTask implements CommandTask {

    private static final DomibusLogger LOGGER = DomibusLoggerFactory.getLogger(DynamicDiscoveryClearEndpointCacheCommandTask.class);

    private final DomibusLocalCacheService domibusLocalCacheService;

    public DynamicDiscoveryClearEndpointCacheCommandTask(DomibusLocalCacheService domibusLocalCacheService) {
        this.domibusLocalCacheService = domibusLocalCacheService;
    }

    @Override
    public boolean canHandle(String command) {
        return StringUtils.equalsIgnoreCase(Command.CLEAR_DYNAMIC_DISCOVERY_ENDPOINT_CACHE, command);
    }

    @Override
    public void execute(Map<String, String> properties) {
        LOGGER.debug("Executing cluster command to clear the local dynamic discovery endpoint cache");
        domibusLocalCacheService.clearCache(DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT);
    }
}
