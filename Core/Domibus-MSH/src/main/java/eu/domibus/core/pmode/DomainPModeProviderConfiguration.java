package eu.domibus.core.pmode;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryPModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

/**
 * @author Cosmin Baciu
 * @since 4.0
 */
@Configuration
public class DomainPModeProviderConfiguration {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomainPModeProviderConfiguration.class);

    private final DynamicPartyNameGenerator dynamicPartyNameGenerator;

    /** Supplies the same stateless naming component to each domain-specific PMode provider. */
    public DomainPModeProviderConfiguration(DynamicPartyNameGenerator dynamicPartyNameGenerator) {
        this.dynamicPartyNameGenerator = dynamicPartyNameGenerator;
    }

    @Bean
    @Scope(BeanDefinition.SCOPE_PROTOTYPE)
    public DynamicDiscoveryPModeProvider domainPModeProvider(Domain domain) {
        LOG.debug("Instantiating the PMode provider for domain [{}]", domain);

        final DynamicDiscoveryPModeProvider pModeProvider = new DynamicDiscoveryPModeProvider(domain, dynamicPartyNameGenerator);
        return pModeProvider;
    }


}
