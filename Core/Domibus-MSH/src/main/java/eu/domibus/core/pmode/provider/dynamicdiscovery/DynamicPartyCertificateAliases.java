package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.StoreEntry;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.parties.DynamicParty;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Collects certificate aliases required by parties and local keys to protect them during discovery writes and cleanup.
 * For example, a dynamic party with PartyId {@code red_gw}, type
 * {@code urn:fdc:peppol.eu:2017:identifiers:ap} and internal name
 * {@code dyn_disc_red_gw_7ae82bf55c923a4c} uses that name as its legacy certificate alias.
 * With an encryption-enabled RSA security profile, its aliases are
 * {@code dyn_disc_red_gw_7ae82bf55c923a4c_rsa_sign} and
 * {@code dyn_disc_red_gw_7ae82bf55c923a4c_rsa_encrypt}. The actual aliases are always
 * obtained from {@link SecurityProfileService#getCertificateAliasForPurpose}, not from PartyId.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Service
public class DynamicPartyCertificateAliases {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicPartyCertificateAliases.class);
    private final PModeProvider pModeProvider;
    private final DynamicPartyDao dynamicPartyDao;
    private final MultiDomainCryptoService cryptoService;
    private final DomainContextProvider domainProvider;
    private final SecurityProfileService securityProfileService;
    private final SecurityProfileProvider securityProfileProvider;

    /** Uses PMode, persisted parties and local keys to collect aliases for discovery writes, cleanup and reporting. */
    public DynamicPartyCertificateAliases(PModeProvider pModeProvider, DynamicPartyDao dynamicPartyDao,
                                          MultiDomainCryptoService cryptoService, DomainContextProvider domainProvider,
                                          SecurityProfileService securityProfileService,
                                          SecurityProfileProvider securityProfileProvider) {
        this.pModeProvider = pModeProvider;
        this.dynamicPartyDao = dynamicPartyDao;
        this.cryptoService = cryptoService;
        this.domainProvider = domainProvider;
        this.securityProfileService = securityProfileService;
        this.securityProfileProvider = securityProfileProvider;
    }

    /**
     * Builds the current domain's set of protected certificate aliases using all configured profiles. Exclusions
     * identify dynamic parties being updated or expired, not permission to exclude static parties/local keys.
     */
    public Set<String> getProtectedAliases(Collection<String> excludedDynamicPartyNames) {
        final List<SecurityProfileConfiguration> configurations = securityProfileProvider.getSecurityProfileConfigurations(domainProvider.getCurrentDomain());
        return getProtectedAliases(excludedDynamicPartyNames, configurations);
    }

    /**
     * Combines parties in the loaded PMode, retained persisted dynamic parties and local keys into a
     * case-insensitive alias set, reusing a caller-provided profile list during cleanup. An alias absent
     * from this set is not proven unused: CA trust or manual configuration may still require it.
     */
    public Set<String> getProtectedAliases(Collection<String> excludedDynamicPartyNames,
                                           List<SecurityProfileConfiguration> configurations) {
        final Set<String> aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        addRetainedPmodePartyAliases(excludedDynamicPartyNames, configurations, aliases);
        addRetainedPersistedPartyAliases(excludedDynamicPartyNames, configurations, aliases);
        addLocalKeyAliases(configurations, aliases);
        LOG.debug("Certificate aliases reserved by other parties and local keys: [{}]", aliases);
        return aliases;
    }

    /** Protects parties in the loaded PMode under legacy and configured security-profile alias conventions; even an excluded dynamic gateway remains protected. */
    private void addRetainedPmodePartyAliases(Collection<String> excludedDynamicPartyNames,
                                             List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        final String gatewayPartyName = pModeProvider.getGatewayParty().getName();
        for (Party party : pModeProvider.findAllParties()) {
            if (party.isDynamic() && excludedDynamicPartyNames.contains(party.getName())
                    && !StringUtils.equalsIgnoreCase(party.getName(), gatewayPartyName)) {
                LOG.debug("Evaluating aliases for dynamic party [{}] separately", party.getName());
                continue;
            }
            addAllProfileAliases(party.getName(), configurations, aliases);
        }
    }

    /** Includes retained DB parties not yet visible in this node's PMode, so local visibility does not imply free aliases. */
    private void addRetainedPersistedPartyAliases(Collection<String> excludedDynamicPartyNames,
                                                 List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        // A dynamic party may be persisted but not yet visible in this node's active PMode.
        for (DynamicParty party : dynamicPartyDao.findDynamicParties()) {
            if (excludedDynamicPartyNames.contains(party.getName())) {
                LOG.debug("Evaluating persisted dynamic party [{}] aliases separately", party.getName());
                continue;
            }
            addAllProfileAliases(party.getName(), configurations, aliases);
        }
    }

    /** Protects keystore names, HSM-suffix-normalized names and configured private-key aliases from DDC writes/deletion. */
    private void addLocalKeyAliases(List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        for (StoreEntry entry : cryptoService.getKeyStoreEntries(domainProvider.getCurrentDomain())) {
            aliases.add(entry.getName());
            aliases.add(securityProfileService.cleanupHsmSuffix(entry.getName()));
        }
        for (SecurityProfileConfiguration configuration : configurations) {
            if (StringUtils.isNotBlank(configuration.getSignaturePrivateKeyAlias())) {
                aliases.add(configuration.getSignaturePrivateKeyAlias());
            }
            if (StringUtils.isNotBlank(configuration.getEncryptionPrivateKeyAlias())) {
                aliases.add(configuration.getEncryptionPrivateKeyAlias());
            }
        }
    }

    /** Includes legacy and every configured profile because a party's effective profile may come from its PMode leg. */
    private void addAllProfileAliases(String partyName, List<SecurityProfileConfiguration> configurations, Set<String> aliases) {
        aliases.addAll(getAliasesForProfile(partyName, null));
        // Effective profiles can come from legs, not only Party.securityProfile.
        for (SecurityProfileConfiguration configuration : configurations) {
            aliases.addAll(getAliasesForProfile(partyName, configuration));
        }
    }

    /**
     * Derives actual aliases from the internal PMode name through SecurityProfileService, not from
     * PartyId or CN. Includes SIGN and, for non-legacy encryption-enabled profiles, ENCRYPT;
     * legacy uses one shared alias. Deriving an alias does not establish whether it exists in the store
     * or whether its certificate was installed by dynamic discovery.
     * This inventory deliberately includes SIGN even when signing is disabled: discovery stores
     * the signing certificate as well. It must not be replaced by the narrower send-time checks
     * that require only the certificate purposes enabled by the effective security profile.
     */
    public Set<String> getAliasesForProfile(String partyName, SecurityProfileConfiguration configuration) {
        final Set<String> aliases = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        aliases.add(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.SIGN));
        if (configuration == null || configuration.isLegacyConfiguration() || !configuration.isEncryptionEnabled()) {
            LOG.debug("No separate ENCRYPT alias required for party [{}] under this security configuration", partyName);
            return aliases;
        }
        aliases.add(securityProfileService.getCertificateAliasForPurpose(partyName, configuration, CertificatePurpose.ENCRYPT));
        return aliases;
    }
}
