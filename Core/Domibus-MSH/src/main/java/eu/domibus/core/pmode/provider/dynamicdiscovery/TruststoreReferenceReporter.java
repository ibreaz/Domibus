package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Read-only startup diagnostic for AS4 truststore aliases without a known party/profile/key reference.
 * A certificate without such a reference is not necessarily installed by DDC or unused for trust validation.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class TruststoreReferenceReporter {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TruststoreReferenceReporter.class);

    private final DynamicPartyCertificateAliases certificateAliases;
    private final PModeProvider pModeProvider;
    private final MultiDomainCryptoService cryptoService;
    private final DomainContextProvider domainContextProvider;
    private final DomainService domainService;
    private final DomibusTaskExecutor taskExecutor;
    private final DomibusPropertyProvider propertyProvider;

    /** Uses the shared certificate-alias service and domain executor; this reporter does not delete certificates. */
    public TruststoreReferenceReporter(DynamicPartyCertificateAliases certificateAliases, PModeProvider pModeProvider,
                                      MultiDomainCryptoService cryptoService, DomainContextProvider domainContextProvider,
                                      DomainService domainService, DomibusTaskExecutor taskExecutor,
                                      DomibusPropertyProvider propertyProvider) {
        this.certificateAliases = certificateAliases;
        this.pModeProvider = pModeProvider;
        this.cryptoService = cryptoService;
        this.domainContextProvider = domainContextProvider;
        this.domainService = domainService;
        this.taskExecutor = taskExecutor;
        this.propertyProvider = propertyProvider;
    }

    /**
     * Reports AS4 truststore references before consumers and Quartz are started by the application
     * listener. Runs directly in single tenancy or waits for each tenant task through the existing
     * domain executor. Diagnostic failures are logged without preventing remaining startup work.
     * Results are local to this node; no cluster-wide snapshot or store modification is performed.
     */
    public void reportAtStartup() {
        if (propertyProvider.isSingleTenantAware()) {
            reportForCurrentDomain();
            return;
        }
        final List<Domain> domains;
        try {
            domains = domainService.getDomains();
        } catch (RuntimeException ex) {
            LOG.warn("Skipping AS4 truststore reference report: domain inventory unavailable; no entries classified", ex);
            return;
        }
        for (Domain domain : domains) {
            try {
                taskExecutor.submit(this::reportForCurrentDomain, domain, ExecutorWaitPolicy.WAIT, 3L, TimeUnit.MINUTES);
            } catch (RuntimeException ex) {
                // Diagnostics must not prevent startup or reporting for the remaining domains.
                LOG.warn("Could not complete AS4 truststore reference report for domain [{}]; no entries classified", domain, ex);
            }
        }
    }

    /**
     * Logs INFO entries with domain, alias and fingerprint for aliases not referenced by the checked
     * parties, security profiles or local keys. Skips domains without PMode and reports only after
     * collecting all these references. Unmatched entries may still support trust validation/manual configuration:
     * this neither proves DDC origin nor authorizes deletion. Uses the application log, not Error Log rows.
     */
    public void reportForCurrentDomain() {
        final Domain domain = domainContextProvider.getCurrentDomain();
        LOG.info("Starting AS4 truststore reference report for domain [{}]", domain);
        try {
            if (!pModeProvider.isConfigurationLoaded()) {
                LOG.info("Skipping AS4 truststore reference report for domain [{}]: no PMode available; no entries classified", domain);
                return;
            }
            // Collect all certificate alias references before reporting entries without a reference. Includes persisted dynamic parties.
            final Set<String> protectedAliases = certificateAliases.getProtectedAliases(Collections.emptySet());
            final List<StoreEntry> entries = cryptoService.getTrustStoreEntries(domain);
            int unmatchedCount = 0;
            for (StoreEntry entry : entries) {
                if (protectedAliases.contains(entry.getName())) {
                    LOG.debug("AS4 truststore alias [{}] in domain [{}] has a known party/profile/key reference", entry.getName(), domain);
                    continue;
                }
                unmatchedCount++;
                LOG.info("AS4 truststore alias [{}], SHA-256 [{}], domain [{}]: no reference identified in the checked party, security-profile and local-key configuration. The certificate may still be required for trust validation or manual configuration; DDC origin is not established. No changes made.",
                        entry.getName(), entry.getFingerprints(), domain);
            }
            LOG.info("AS4 truststore reference report for domain [{}]: [{}] entries checked, [{}] without an identified reference. Local-node snapshot only; not evidence of safe deletion. No changes made.",
                    domain, entries.size(), unmatchedCount);
        } catch (RuntimeException ex) {
            // Incomplete or unavailable certificate alias references do not establish that certificates are unused.
            LOG.warn("AS4 truststore reference report unavailable or incomplete for domain [{}]; no changes made", domain, ex);
        } finally {
            LOG.info("Finished AS4 truststore reference report execution for domain [{}]", domain);
        }
    }
}
