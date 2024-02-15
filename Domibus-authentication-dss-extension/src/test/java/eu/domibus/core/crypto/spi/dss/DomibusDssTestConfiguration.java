package eu.domibus.core.crypto.spi.dss;

import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.plugin.AbstractBackendConnector;
import eu.domibus.test.common.BackendConnectorMock;
import eu.europa.esig.dss.tsl.source.TLSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;

import java.util.List;

@Configuration
public class DomibusDssTestConfiguration {
    @Autowired
    private DomibusPropertyExtService domibusPropertyExtService;

    // AbstractIT creates a multi-tenancy environment and this affects the DssConfiguration.otherTrustedLists Bean
    // Tapas does not use multi-tenancy, so we can ignore it
    @Bean
    @Primary
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    public CustomTrustedLists otherTrustedLists() {
        final List<TLSource> otherTrustedLists = new CustomTrustedListPropertyMapper(domibusPropertyExtService).map();
        return new CustomTrustedLists(otherTrustedLists);
    }

    @Bean
    public AbstractBackendConnector domibusBackend() {
        return new BackendConnectorMock("domibusBackend");
    }
}
