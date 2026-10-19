package eu.domibus.core.ebms3.sender;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies explicit discovery-source selection, domain defaults and disabled discovery behavior.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
class UserMessageSenderDynamicDiscoveryValueSourceIT extends AbstractTomcatTestIT {

    @Autowired
    private UserMessageSender userMessageSender;

    @Autowired
    private DomibusPropertyProvider domibusPropertyProvider;

    private String originalDynamicDiscoveryEnabled;
    private String originalLookupSource;

    @BeforeEach
    void saveProperties() {
        originalDynamicDiscoveryEnabled = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY);
        originalLookupSource = domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE);
    }

    @AfterEach
    void restoreProperties() {
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, originalDynamicDiscoveryEnabled);
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, originalLookupSource);
    }

    @Test
    void explicitPartyToOverridesFinalRecipientDomainDefault() {
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, DynamicDiscoveryValueSource.FINAL_RECIPIENT.name());

        assertEquals(DynamicDiscoveryValueSource.PARTY_TO,
                userMessageSender.getDynamicDiscoveryValueSource(DynamicDiscoveryValueSource.PARTY_TO));
    }

    @Test
    void explicitFinalRecipientOverridesPartyToDomainDefault() {
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, DynamicDiscoveryValueSource.PARTY_TO.name());

        assertEquals(DynamicDiscoveryValueSource.FINAL_RECIPIENT,
                userMessageSender.getDynamicDiscoveryValueSource(DynamicDiscoveryValueSource.FINAL_RECIPIENT));
    }

    @Test
    void omittedSourceUsesDomainDefault() {
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "true");
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, DynamicDiscoveryValueSource.PARTY_TO.name());

        assertEquals(DynamicDiscoveryValueSource.PARTY_TO, userMessageSender.getDynamicDiscoveryValueSource(null));
    }

    @Test
    void disabledDiscoveryIgnoresExplicitSource() {
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY, "false");
        domibusPropertyProvider.setProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE, DynamicDiscoveryValueSource.PARTY_TO.name());

        assertNull(userMessageSender.getDynamicDiscoveryValueSource(DynamicDiscoveryValueSource.FINAL_RECIPIENT));
    }
}
