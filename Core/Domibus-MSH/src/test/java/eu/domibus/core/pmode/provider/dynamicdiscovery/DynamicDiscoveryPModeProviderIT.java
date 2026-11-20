package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.core.util.SecurityProviderServiceImpl;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.crypto.SecurityProviderService;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.common.model.configuration.BusinessProcesses;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.pmode.provider.CachingPModeProvider;
import eu.domibus.core.party.DynamicPartyDao;
import org.mockito.Mockito;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.RandomUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author François Gautier
 * @since 4.1.4
 */
public class DynamicDiscoveryPModeProviderIT {

    private final DomibusPropertyProvider securityProviderProperties = org.mockito.Mockito.mock(DomibusPropertyProvider.class);

    private final SecurityProviderService securityProviderService = new SecurityProviderServiceImpl(securityProviderProperties);


    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryPModeProviderIT.class);
    public static final String PARTY_IDENTIFIER = "Name";

    private final DynamicDiscoveryPModeProvider dynamicDiscoveryPModeProvider = new DynamicDiscoveryPModeProvider(
            null, new DynamicPartyNameGenerator(securityProviderService), Mockito.mock(DynamicDiscoveryCertificateStoreService.class));

    private final CachingPModeProvider cachingPModeProvider = new DynamicDiscoveryPModeProvider(
            DomainService.DEFAULT_DOMAIN, new DynamicPartyNameGenerator(securityProviderService), Mockito.mock(DynamicDiscoveryCertificateStoreService.class));

    @BeforeEach
    public void setUp() {
        ReflectionTestUtils.setField(cachingPModeProvider, "configuration", getConfiguration());
        ReflectionTestUtils.setField(dynamicDiscoveryPModeProvider, "dynamicPartyDao", Mockito.mock(DynamicPartyDao.class));
    }

    /** The public party-list snapshot remains stable while this provider registers a party. */
    @Test
    public void partyListSnapshotIsStableWhileRegisteringDynamicParty() throws Exception {
        ReflectionTestUtils.setField(dynamicDiscoveryPModeProvider, "configuration", getConfiguration());
        final CountDownLatch snapshotRead = new CountDownLatch(1);
        final CountDownLatch registrationFinished = new CountDownLatch(1);
        Callable<List<Party>> getPartiesAndDoStuff = () -> {

            List<Party> parties;
            LOG.info("concurrentAccessReadWrite -> Start Thread getParties " + Thread.currentThread().getName());
            parties = dynamicDiscoveryPModeProvider.findAllParties();
            snapshotRead.countDown();
            assertTrue(registrationFinished.await(10, TimeUnit.SECONDS));
            for (final Party party : parties) {
                assertFalse(party.isDynamic(), "The earlier snapshot must not include the later registration");
            }
            LOG.info("concurrentAccessReadWrite -> End Thread getParties " + Thread.currentThread().getName());
            return parties;
        };

        Callable<Party> modifyConfigSynchronized = () -> {
            assertTrue(snapshotRead.await(10, TimeUnit.SECONDS));
            LOG.info("concurrentAccessReadWrite -> Start Thread createOrUpdateParty " + Thread.currentThread().getName());
            try {
                return dynamicDiscoveryPModeProvider.createOrUpdateParty(PARTY_IDENTIFIER, "type", "endpoint", "rsa");
            } finally {
                registrationFinished.countDown();
            }
        };

        ExecutorService ex = Executors.newFixedThreadPool(2);

        Future<List<Party>> get = ex.submit(getPartiesAndDoStuff);
        Future<Party> modify = ex.submit(modifyConfigSynchronized);

        try {
            List<Party> parties = get.get(10, TimeUnit.SECONDS);
            Party party = modify.get(10, TimeUnit.SECONDS);

            //Parties does not have the new party
            final String expectedPartyName = new DynamicPartyNameGenerator(securityProviderService).generatePartyName(PARTY_IDENTIFIER, "type");
            assertFalse(parties.stream().anyMatch(p -> expectedPartyName.equalsIgnoreCase(p.getName())));
            assertNotNull(party);
            assertEquals(expectedPartyName, party.getName());
            assertEquals(PARTY_IDENTIFIER, party.getIdentifiers().getFirst().getPartyId());
        } finally {
            ex.shutdownNow();
        }

    }

    /**
     * This test is just an example to reproduce the issue described by EDELIVERY-6522 when there are concurrent access issues
     * When fetched DDC metadata will be cached in concurrent safe way - this test must be also updated/removed
     */
    @Test
    public void test_UpdateConfigurationParty_FindPartyName() throws Exception {
        ReflectionTestUtils.setField(dynamicDiscoveryPModeProvider, "configuration", getConfiguration());

        final String partyIdentifier = "PIT000158";
        final String partyType = "urn:fdc:peppol.eu:2017:identifiers:ap";
        final String partyUrl = "https://notier.regione.emilia-romagna.it/oxalis/as4";
        PartyId partyId = new PartyId();
        partyId.setValue(partyIdentifier);
        partyId.setType(partyType);

        Callable<Party> updateConfigPartyTask = () -> {
            // update the configuration
            // but sleep a variable time before doing this
            int sleepTime = RandomUtils.nextInt(10, 51);
            LOG.info("test_UpdateConfigurationParty_FindPartyName -> Sleep first=[{}]", sleepTime);
            sleepNicely(sleepTime);
            LOG.info("test_UpdateConfigurationParty_FindPartyName -> Start Thread updateConfigurationParty " + Thread.currentThread().getName());
            Party party = dynamicDiscoveryPModeProvider.createOrUpdateParty(partyIdentifier, partyType, partyUrl, "rsa");
            LOG.info("test_UpdateConfigurationParty_FindPartyName -> End Thread updateConfigurationParty " + Thread.currentThread().getName());
            return party;
        };

        int nbThreads = 20;
        ExecutorService executorUpdate = Executors.newFixedThreadPool(nbThreads);
        List<Callable<Party>> tasksList = new ArrayList<>();
        for (int i =0; i < nbThreads; i++) {
            tasksList.add(updateConfigPartyTask);
        }

        try {
            final List<Future<Party>> results = executorUpdate.invokeAll(tasksList);
            final Party registered = results.getFirst().get(10, TimeUnit.SECONDS);
            assertEquals(new DynamicPartyNameGenerator(securityProviderService).generatePartyName(partyIdentifier, partyType), registered.getName());
            for (Future<Party> result : results) {
                assertSame(registered, result.get(10, TimeUnit.SECONDS),
                        "Concurrent registration within one provider must reuse the same party");
            }
            assertEquals(4, dynamicDiscoveryPModeProvider.getConfiguration().getBusinessProcesses().getParties().size());
            final EbMS3Exception missingOnOtherProvider = assertThrows(EbMS3Exception.class,
                    () -> cachingPModeProvider.findPartyName(partyId));
            assertTrue(missingOnOtherProvider.getMessage().contains("No matching party found"));
        } finally {
            executorUpdate.shutdownNow();
        }
    }


    private Configuration getConfiguration() {
        Configuration configuration = new Configuration();
        BusinessProcesses businessProcesses = new BusinessProcesses();
        businessProcesses.setParties(new ArrayList<>(Arrays.asList(new Party(), new Party(), new Party())));
        configuration.setBusinessProcesses(businessProcesses);
        return configuration;
    }
    private void sleepNicely(int i) {
        try {
            Thread.sleep(i);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.info(Thread.currentThread().getName() + " was interrupted during sleep of {} ", i);
        }
    }
}
