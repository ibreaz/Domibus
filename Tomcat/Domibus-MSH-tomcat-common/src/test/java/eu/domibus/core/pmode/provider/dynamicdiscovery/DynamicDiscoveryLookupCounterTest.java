package eu.domibus.core.pmode.provider.dynamicdiscovery;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryServicePEPPOLConfigurationMockup.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the real SMP fixture counter without starting application transactions or PMode writers. */
class DynamicDiscoveryLookupCounterTest {
    @ParameterizedTest(name = "Distinct recipients: {0}")
    @ValueSource(booleans = {false, true})
    void concurrentLookupsMustNotLoseCounterUpdates(boolean distinctRecipients) throws Exception {
        final Map<String, Integer> previousCounters = new HashMap<>(lookupCounter);
        final Map<String, FinalRecipientConfiguration> previousParticipants = new HashMap<>(participantConfigurations);
        final int workers = 16;
        final int lookupsPerWorker = 2000;
        final ExecutorService executor = Executors.newFixedThreadPool(workers);
        final CountDownLatch ready = new CountDownLatch(workers);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<?>> results = new ArrayList<>();
        try {
            final DynamicDiscoveryServicePEPPOL fixture = new DynamicDiscoveryServicePEPPOLConfigurationMockup()
                    .dynamicDiscoveryServicePEPPOL();
            lookupCounter.clear();
            final String[][] recipients = new String[workers][lookupsPerWorker];
            for (int worker = 0; worker < workers; worker++) {
                for (int lookup = 0; lookup < lookupsPerWorker; lookup++) {
                    final String recipient = distinctRecipients ? "counter-test-" + worker + "-" + lookup : FINAL_RECIPIENT1;
                    recipients[worker][lookup] = recipient;
                    participantConfigurations.put(recipient, participantConfigurations.get(FINAL_RECIPIENT1));
                }
            }
            for (int i = 0; i < workers; i++) {
                final String[] workerRecipients = recipients[i];
                results.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    for (int lookup = 0; lookup < lookupsPerWorker; lookup++) {
                        assertNotNull(fixture.discoverEndpoint(workerRecipients[lookup], null, null, null, null));
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> result : results) {
                result.get(20, TimeUnit.SECONDS);
            }
            assertAll("Concurrent fixture counters",
                    () -> assertEquals(workers * lookupsPerWorker, lookupCounter.values().stream().mapToInt(Integer::intValue).sum(),
                            "Every completed mock SMP lookup must be counted"),
                    () -> assertEquals(distinctRecipients ? workers * lookupsPerWorker : 1, lookupCounter.size(),
                            "Concurrent insertion must preserve the number of recipients"),
                    () -> assertTrue(new HashMap<>(lookupCounter).equals(lookupCounter),
                            "The shared map and its snapshot must agree"));
        } finally {
            start.countDown();
            executor.shutdown();
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
            }
            lookupCounter.clear();
            lookupCounter.putAll(previousCounters);
            participantConfigurations.clear();
            participantConfigurations.putAll(previousParticipants);
        }
    }
}
