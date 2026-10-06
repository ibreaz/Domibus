package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.lock.DomibusSynchronizationException;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.*;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.common.model.parties.DynamicIdentifier;
import eu.domibus.common.model.parties.DynamicParty;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.message.UserMessageServiceHelper;
import eu.domibus.core.message.dictionary.PartyIdDictionaryService;
import eu.domibus.core.message.pull.MpcService;
import eu.domibus.core.party.DynamicPartyDao;
import eu.domibus.core.pmode.provider.CachingPModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.PModeMismatchException;
import eu.domibus.messaging.PModeMissingException;
import jakarta.persistence.PersistenceException;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.naming.InvalidNameException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.stream.Collectors;

import static eu.domibus.api.cache.DomibusLocalCacheService.DYNAMIC_DISCOVERY_ENDPOINT;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * Resolves parties for exchanges using dynamic PMode processes when dynamic discovery is enabled.
 * Sending PUSH can discover endpoint and certificate metadata through FINAL_RECIPIENT or PARTY_TO;
 * a usable static PARTY_TO is resolved before SMP lookup. Parties are matched by PartyId/type,
 * separately from their internal PMode names, with static configuration protected from updates.
 * Receiving and PULL do not perform SMP lookup. Their party registration remains subject to
 * process matching; message security and sender authorization are checked by their own services.
 * Persists dynamic party configuration and restores it with process associations after PMode updates.
 */

public class DynamicDiscoveryPModeProvider extends CachingPModeProvider {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryPModeProvider.class);

    @Autowired
    protected DomainContextProvider domainProvider;

    @Autowired
    @Qualifier("dynamicDiscoveryServiceOASIS")
    private DynamicDiscoveryService dynamicDiscoveryServiceOASIS;

    @Autowired
    @Qualifier("dynamicDiscoveryServicePEPPOL")
    private DynamicDiscoveryService dynamicDiscoveryServicePEPPOL;

    protected DynamicDiscoveryService dynamicDiscoveryService = null;

    @Autowired
    protected CertificateService certificateService;

    @Autowired
    protected PartyIdDictionaryService partyIdDictionaryService;

    @Autowired
    protected DomibusLocalCacheService domibusLocalCacheService;

    @Autowired
    protected UserMessageServiceHelper userMessageServiceHelper;

    @Autowired
    private DynamicDiscoveryEndpointValidator endpointValidator;

    @Autowired
    private DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    @Autowired
    private DynamicDiscoveryCertificateResolver certificateResolver;

    @Autowired
    protected DynamicPartyDao dynamicPartyDao;

    @Autowired
    private MpcService mpcService;

    @Autowired
    private DynamicDiscoveryHelper dynamicDiscoveryHelper;

    protected Collection<eu.domibus.common.model.configuration.Process> dynamicResponderProcesses;
    protected Collection<eu.domibus.common.model.configuration.Process> dynamicInitiatorProcesses;

    // default type in eDelivery profile
    protected static final String URN_TYPE_VALUE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";
    protected static final String DEFAULT_RESPONDER_ROLE = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver";
    protected static final String MSH_ENDPOINT = "msh_endpoint";

    private final DynamicPartyNameGenerator dynamicPartyNameGenerator;
    private final DynamicDiscoveryCertificateStoreService certificateStoreService;

    /** Creates the domain-specific provider with shared naming and certificate-store services. */
    public DynamicDiscoveryPModeProvider(Domain domain, DynamicPartyNameGenerator dynamicPartyNameGenerator,
                                         DynamicDiscoveryCertificateStoreService certificateStoreService) {
        super(domain);
        this.dynamicPartyNameGenerator = dynamicPartyNameGenerator;
        this.certificateStoreService = certificateStoreService;
    }

    @Override
    public void init() {
        load();
    }

    @Override
    protected void load() {
        super.load();

        LOG.debug("Initialising the dynamic discovery configuration.");
        dynamicResponderProcesses = findDynamicResponderProcesses();
        dynamicInitiatorProcesses = findDynamicSenderProcesses();
        if (DynamicDiscoveryClientSpecification.PEPPOL.getName().equalsIgnoreCase(domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_CLIENT_SPECIFICATION))) {
            dynamicDiscoveryService = dynamicDiscoveryServicePEPPOL;
        } else { // OASIS client is used by default
            dynamicDiscoveryService = dynamicDiscoveryServiceOASIS;
        }
    }

    @Override
    public void propertyValueChanged(String domainCode, String propertyName, String propertyValue) {
        if (dynamicDiscoveryService == null) {
            LOG.debug("The dynamic discovery service is not initialized yet.");
            return;
        }
        LOG.info("Clearing the dynamic discovery cache for the current domain due to change of property [{}]", propertyName);
        dynamicDiscoveryService.clearDynamicDiscoveryClientCache();
    }

    public void onTlsMshTrustStoreChanged() {
        if (dynamicDiscoveryService == null) {
            LOG.debug("The dynamic discovery service is not initialized yet.");
            return;
        }
        LOG.info("Clearing the dynamic discovery cache for the current domain due to change of the TLS MSH truststore");
        dynamicDiscoveryService.clearDynamicDiscoveryClientCache();
    }

    public void onDomibusTrustStoreChanged() {
        if (dynamicDiscoveryService == null) {
            LOG.debug("The dynamic discovery service is not initialized yet.");
            return;
        }
        LOG.info("Clearing the dynamic discovery cache for the current domain due to change of the truststore");
        dynamicDiscoveryService.clearDynamicDiscoveryClientCache();
    }

    public Collection<eu.domibus.common.model.configuration.Process> getDynamicProcesses(ProcessingType processingType, final MSHRole mshRole) {
        // TODO investigate why the configuration is empty when these lists are initialized in the first place
        if (CollectionUtils.isEmpty(dynamicResponderProcesses) && CollectionUtils.isEmpty(dynamicInitiatorProcesses)) {
            // this is needed when the processes were not initialized in the init()
            LOG.debug("Refreshing the configuration.");
            refresh();
        }

        Collection<eu.domibus.common.model.configuration.Process> processes;
        if (processingType == ProcessingType.PUSH) {
            processes = MSHRole.SENDING == mshRole ? dynamicResponderProcesses : dynamicInitiatorProcesses;
        } else {
            processes = MSHRole.SENDING == mshRole ? dynamicInitiatorProcesses : dynamicResponderProcesses;
        }
        LOG.debug("Filtering dynamic processes for processingType [{}] and MSHRole [{}]. Found [{}] processes", processingType, mshRole, processes.size());
        processes = processes.stream()
                .filter(process -> getProcessingType(process) == processingType)
                .collect(Collectors.toList());
        LOG.debug("After filtering, found [{}] processes for processingType [{}] and MSHRole [{}]", processes.size(), processingType, mshRole);
        return processes;
    }

    public Collection<eu.domibus.common.model.configuration.Process> getDynamicProcesses(final MSHRole mshRole) {
        // TODO investigate why the configuration is empty when these lists are initialized in the first place
        if (CollectionUtils.isEmpty(dynamicResponderProcesses) && CollectionUtils.isEmpty(dynamicInitiatorProcesses)) {
            // this is needed when the processes were not initialized in the init()
            LOG.info("Refreshing the configuration.");
            refresh();
        }

        return MSHRole.SENDING.equals(mshRole) ? dynamicResponderProcesses : dynamicInitiatorProcesses;
    }

    protected Collection<eu.domibus.common.model.configuration.Process> findDynamicResponderProcesses() {
        final Collection<eu.domibus.common.model.configuration.Process> result = new ArrayList<>();
        for (final eu.domibus.common.model.configuration.Process process : this.doGetConfiguration().getBusinessProcesses().getProcesses()) {
            if (process.isDynamicResponder() && (process.isDynamicInitiator() || process.getInitiatorParties().contains(doGetConfiguration().getParty()))) {
                if (!process.getInitiatorParties().contains(doGetConfiguration().getParty())) {
                    throw new ConfigurationException(process + " does not contain self party " + doGetConfiguration().getParty() + " as an initiator party.");
                }
                LOG.debug("Found dynamic receiver process: " + process.getName());
                result.add(process);
            }
        }
        return result;
    }

    protected Collection<eu.domibus.common.model.configuration.Process> findDynamicSenderProcesses() {
        final Collection<eu.domibus.common.model.configuration.Process> result = new ArrayList<>();
        for (final eu.domibus.common.model.configuration.Process process : this.doGetConfiguration().getBusinessProcesses().getProcesses()) {
            if (process.isDynamicInitiator() && (process.isDynamicResponder() || process.getResponderParties().contains(doGetConfiguration().getParty()))) {
                if (!process.getResponderParties().contains(doGetConfiguration().getParty())) {
                    throw new ConfigurationException(process + " does not contain self party " + doGetConfiguration().getParty() + " as a responder party.");
                }
                LOG.debug("Found dynamic sender process: " + process.getName());
                result.add(process);
            }
        }
        return result;
    }

    /**
     * Method validates if dynamic discovery is enabled for current domain.
     *
     * @return true if domibus.dynamicdiscovery.useDynamicDiscovery is enabled for the current domain.
     */
    protected boolean useDynamicDiscovery() {
        boolean useDynamicDiscovery = domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY);
        LOG.debug("Dynamic discovery enabled: [{}]", useDynamicDiscovery);
        return useDynamicDiscovery;
    }

    /* Method finds MessageExchangeConfiguration for the given parameters.
     * If property domibus.dynamicdiscovery.useDynamicDiscovery is false, only static search is done
     * else (if static search did not return result) also dynamic discovery is executed.
     * this call has the side effect of setting the partTo field in the userMessage, when dynamic discovery is used
     */
    @Override
    public MessageExchangeConfiguration findUserMessageExchangeContext(final UserMessage userMessage,
                                                                       final MSHRole mshRole,
                                                                       ProcessingType processingType,
                                                                       final SecurityProfile securityProfile,
                                                                       DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        String logMessage = null;
        try {
            final MessageExchangeConfiguration exchangeConfig = super.findUserMessageExchangeContext(userMessage, mshRole, processingType, securityProfile, true);

            if (useDynamicDiscovery() && mshRole == MSHRole.SENDING) { // on the sending side only
                if (processingType == ProcessingType.PUSH) {
                    dynamicDiscoveryValueSource = resolveDynamicDiscoveryValueSource(dynamicDiscoveryValueSource);
                    verifyDynamicReceiverLookup(userMessage, exchangeConfig, dynamicDiscoveryValueSource);
                }
                try {
                    verifyIfReceiverPublicCertificateIsInTheTruststore(userMessage, exchangeConfig);
                } catch (final EbMS3Exception e) {
                    // if the receiver's public certificate is not in the truststore, we just prepare the error message and rethrow the exception
                    logMessage = "Receiver public certificate not found in the truststore";
                    throw e;
                }
            }
            return exchangeConfig;
        } catch (final PModeMismatchException pme) {
            // we still throw an EBMS3Exception to the outside world
            throw EbMS3ExceptionBuilder.getInstance()
                    .cause(pme)
                    .build();
        } catch (final PModeMissingException pme) {
            // we still throw an EBMS3Exception to the outside world; no point retrying via dynamic
            // discovery here - it means there is no local pMode at all, so an SMP lookup cannot help.
            throw EbMS3ExceptionBuilder.getInstance()
                    .cause(pme)
                    .build();
        } catch (final EbMS3Exception e) {
            String message = StringUtils.defaultIfBlank(logMessage, "pModeKey/" + (mshRole == MSHRole.SENDING ? "receiver" : "sender") + " not found");
            if (useDynamicDiscovery()) {
                LOG.debug("Error while finding UserMessageExchangeContext before dynamic discovery", e);
                LOG.info(message + ", starting the dynamic discovery process: [{}]", e.getMessage());
                doDynamicDiscovery(userMessage, mshRole, processingType, dynamicDiscoveryValueSource);
            } else {
                LOG.error(message + " and dynamic discovery is not enabled! Check property [{}] for current domain [{}]: [{}]", DOMIBUS_SMLZONE, domainProvider.getCurrentDomain(), e.getMessage());
                throw e;
            }
        }
        LOG.debug("Recalling findUserMessageExchangeContext after the dynamic discovery");
        return super.findUserMessageExchangeContext(userMessage, mshRole, processingType, securityProfile, false);
    }

    /**
     * Extracted from the PUSH discovery branch so lookup verification and restoration use the same
     * source: preserve an explicit submission value, otherwise read the current domain's configured default.
     */
    private DynamicDiscoveryValueSource resolveDynamicDiscoveryValueSource(DynamicDiscoveryValueSource source) {
        if (source != null) {
            LOG.debug("Using supplied discovery source [{}]", source);
            return source;
        }
        final DynamicDiscoveryValueSource configuredSource = DynamicDiscoveryValueSource.valueOf(
                domibusPropertyProvider.getProperty(DOMIBUS_DYNAMICDISCOVERY_LOOKUP_SOURCE));
        LOG.debug("Using configured discovery source [{}]", configuredSource);
        return configuredSource;
    }

    /**
     * Prevents an already resolved dynamic PUSH party from bypassing its source-specific lookup URL.
     * Throws a correlated EBMS:0010 when the URL is absent so the surrounding exchange-resolution
     * flow enters existing discovery/restoration handling. Static receivers are not subject to this check.
     */
    private void verifyDynamicReceiverLookup(UserMessage userMessage, MessageExchangeConfiguration exchangeConfig,
                                             DynamicDiscoveryValueSource source) throws EbMS3Exception {
        final Party receiverParty = getPartyByName(exchangeConfig.getReceiverParty());
        if (receiverParty == null || !receiverParty.isDynamic()) {
            LOG.debug("Skipping dynamic lookup verification for receiver [{}]", exchangeConfig.getReceiverParty());
            return;
        }
        if (StringUtils.isNotBlank(dynamicDiscoveryLookupService.getEndpointURL(userMessage, receiverParty.getName(), source))) {
            LOG.debug("Discovery lookup URL is available for receiver [{}] and source [{}]", receiverParty.getName(), source);
            return;
        }
        LOG.debug("Restoring missing discovery lookup URL for receiver [{}] and source [{}]", receiverParty.getName(), source);
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                .message("Discovery lookup URL missing for receiver [" + receiverParty.getName() + "]; restoring discovery configuration")
                .refToMessageId(userMessage.getMessageId())
                .build();
    }

    /**
     * Checks dynamic receivers against the effective sending profile and its required SIGN/ENCRYPT
     * aliases, rather than treating the party name as the only certificate alias. A missing entry
     * raises a correlated EBMS:0003 to trigger restoration; static receivers are left to normal send validation.
     */
    protected void verifyIfReceiverPublicCertificateIsInTheTruststore(final UserMessage userMessage, final MessageExchangeConfiguration exchangeConfig) throws EbMS3Exception {
        Party receiverParty = this.getPartyByName(exchangeConfig.getReceiverParty());

        if (receiverParty == null) { // the receiver party was not yet added to the PMode
            LOG.debug("Receiver party [{}] not found in the PMode", exchangeConfig.getReceiverParty());
            return;
        }

        if (!receiverParty.isDynamic()) {
            LOG.debug("Receiver party [{}] is not dynamic, skipping the verification of the public certificate", receiverParty.getName());
            return;
        }

        // only for dynamic parties that were added/found in the pmode:
        // the party could be discovered a while ago and is still cached in the PMode memory and found above;
        // we verify if the receiver's certificate is still in the truststore(someone could have overridden the truststore)
        LOG.info("Checking public certificate for dynamic receiver party [{}]", receiverParty.getName());

        final SecurityProfileConfiguration securityProfileConfiguration = resolveSendingSecurityProfile(exchangeConfig);
        final String missingAlias = endpointValidator.findMissingReceiverCertificateAlias(receiverParty, securityProfileConfiguration, userMessage.getMessageId());
        if (missingAlias != null) {
            LOG.info("Could not find required certificate alias [{}] for receiver party [{}]. Triggering dynamic discovery", missingAlias, receiverParty.getName());
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Could not find public certificate for receiver party [" + receiverParty.getName() + "] in the truststore. Triggering dynamic discovery")
                    .refToMessageId(userMessage.getMessageId())
                    .build();
        }
    }

    protected void doDynamicDiscovery(final UserMessage userMessage, final MSHRole mshRole, ProcessingType processingType, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        if (processingType == ProcessingType.PULL) {
            doDynamicDiscoveryForPull(userMessage, mshRole);
        } else {
            doDynamicDiscoveryForPush(userMessage, mshRole, dynamicDiscoveryValueSource);
        }
    }

    private void doDynamicDiscoveryForPush(UserMessage userMessage, MSHRole mshRole, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        if (MSHRole.RECEIVING.equals(mshRole)) {
            synchronizedCall(() -> addSenderParty(userMessage));
        } else {
            //MSHRole.SENDING
            Collection<Process> candidates = getCandidateProcesses(userMessage, ProcessingType.PUSH, mshRole);

            dynamicDiscoveryValueSource = resolveDynamicDiscoveryValueSource(dynamicDiscoveryValueSource);

            final DynamicDiscoveryCheckResult dynamicDiscoveryCheckResult = checkIfDynamicDiscoveryShouldBePerformed(userMessage, candidates, dynamicDiscoveryValueSource);

            final String dynamicDiscoveryLookupCacheKey = dynamicDiscoveryCheckResult.getDynamicDiscoveryLookupCacheKey();
            if (dynamicDiscoveryCheckResult.isPerformDynamicDiscovery()) {
                // do the lookup
                lookupAndUpdateConfigurationForToPartyId(dynamicDiscoveryLookupCacheKey, userMessage, dynamicDiscoveryValueSource);
            } else {
                LOG.debug("Skip DDC restoration: receiver identity and required certificates are available for lookup key [{}]", dynamicDiscoveryLookupCacheKey);
            }
        }
    }

    private void doDynamicDiscoveryForPull(UserMessage userMessage, MSHRole mshRole) throws EbMS3Exception {
        // for processingType PULL, we skip DDC lookup for both SENDING and RECEIVING modes
        // we just add the party to the pMode, and link it to the matching candidate process(es?)
        if (MSHRole.RECEIVING == mshRole) {
            LOG.info("Dynamic discovery is not performed for PULL processing type in RECEIVING mode.");
        } else {
            //MSHRole.SENDING
            PartyId partyId = userMessageServiceHelper.getPartyTo(userMessage);
            // if party to is not set, we try to extract it from the mpc value
            if (partyId == null) {
                if (mpcService.containsInitiatorParty(userMessage.getMpcValue())) {
                    LOG.debug("'To Party' not set in the UserMessage, trying to extract it from the MPC value [{}]", userMessage.getMpcValue());
                    String mpcToPartyId = mpcService.extractInitiator(userMessage.getMpcValue());
                    To to = dynamicDiscoveryHelper.getDynamicPartyTo(mpcToPartyId);
                    LOG.debug("Extracted 'To Party' [{}] from the MPC value [{}]", to, userMessage.getMpcValue());
                    userMessage.getPartyInfo().setTo(to);
                }
            }
            synchronizedCall(() -> addReceiverPartyInPull(userMessage, userMessageServiceHelper.getPartyTo(userMessage)));
        }
    }

    private Collection<Process> getCandidateProcesses(UserMessage userMessage, ProcessingType processingType, MSHRole mshRole) throws EbMS3Exception {
        Collection<Process> candidates = findDynamicCandidateProcesses(userMessage, processingType, mshRole);
        LOG.info("Found [{}] dynamic discovery process candidates: [{}]. Processing type:[{}], MSHRole: [{}]",
                candidates.size(), getProcessNames(candidates), processingType, mshRole);

        if (candidates.isEmpty()) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("No matching dynamic discovery processes found for message.")
                    .refToMessageId(userMessage.getMessageId())
                    .build();
        }

        LOG.info("Found [{}] dynamic discovery candidates: [{}]. MSHRole: [{}]", candidates.size(), getProcessNames(candidates), mshRole);
        return candidates;
    }

    protected void persistAndSignal(Party configurationParty) {
        if (!configurationParty.isDynamic()) {
            LOG.debug("Party [{}] is static; skipping persist and cluster signaling for dynamic discovery", configurationParty.getName());
            return;
        }
        final Configuration conf = doGetConfiguration(); // from memory
        // we persist the party so that it can be retrieved on any node
        dynamicPartyDao.persistDynamicParty(conf, configurationParty);

        // signal to the nodes in cluster
        signalService.signalPModePartyAdded(configurationParty.getName());
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public void removePartiesAndPersist(List<String> partyNamesToDelete) {
        if (CollectionUtils.isEmpty(partyNamesToDelete)) {
            LOG.debug("No parties to delete");
            return;
        }

        LOG.info("Preparing to delete the following parties [{}] from pMode", partyNamesToDelete);
        try {
            synchronizedCall(() -> doRemovePartiesAndPersist(partyNamesToDelete));
        } catch (EbMS3Exception ignored) {
            LOG.trace("Ignored exception ", ignored);
        } catch (Exception ex) {
            LOG.error("Error occurred while removing parties and persisting the pMode", ex);
            throw new DomibusSynchronizationException("Error occurred while removing parties and persisting the pMode", ex);
        }
    }

    /**
     * Remove the provided parties from the PMode party list businessProcesses->parties and from each process initiator and responder parties
     */
    @Override
    public void removeParties(List<String> partyNames) {
        LOG.info("Preparing to remove the following  parties [{}] from pMode", partyNames);
        for (String partyName : partyNames) {
            LOG.info("Removing from the PMode the party with name [{}]", partyName);

            removeParty(partyName);
        }
    }

    private void doRemovePartiesAndPersist(List<String> partyNamesToDelete) {
        removeParties(partyNamesToDelete);

        for (String partyName : partyNamesToDelete) {
            dynamicPartyDao.deleteByName(partyName);
        }

        LOG.info("Signaling deleted parties [{}] from pMode", partyNamesToDelete);
        signalService.signalDeletePmodeParties(partyNamesToDelete);
    }

    /**
     * Resolves an incoming From PartyId/type under eligible dynamic-initiator processes without SMP.
     * Reuses an existing sender without replacing its endpoint, profile, identifiers or associations:
     * an incoming message supplies no replacement discovery configuration. Registers and persists only
     * an unknown sender; normal exchange and security checks still follow this operation.
     */
    private void addSenderParty(UserMessage userMessage) throws EbMS3Exception {
        Collection<Process> candidates = getCandidateProcesses(userMessage, ProcessingType.PUSH, MSHRole.RECEIVING);

        PartyId fromPartyId = getFromPartyId(userMessage);
        final Party existingSender;
        try {
            existingSender = resolveOrRestorePartyForDynamicRegistration(fromPartyId.getValue(), fromPartyId.getType());
        } catch (EbMS3Exception e) {
            e.setRefToMessageId(userMessage.getMessageId());
            LOG.debug("Incoming sender registration rejected for message [{}]", userMessage.getMessageId(), e);
            throw e;
        }
        if (existingSender != null) {
            // Known senders already match eligible dynamic-initiator processes without explicit membership.
            // Receiving supplies no discovered configuration; full process validation still runs afterwards.
            LOG.debug("Reusing existing sender [{}] with identifier [{}] and type [{}] for incoming message [{}]; preserving configuration and process associations",
                    existingSender.getName(), fromPartyId.getValue(), fromPartyId.getType(), userMessage.getMessageId());
            return;
        }

        Party party = createOrUpdatePartyForMessage(userMessage, fromPartyId.getValue(), fromPartyId.getType(), null, null);
        updateInitiatorPartiesInPmode(candidates, party);

        //we persist the party so that it can be retrieved on any node
        persistAndSignal(party);
    }

    private List<String> getProcessNames(Collection<Process> candidates) {
        return candidates.stream().map(Process::getName).collect(Collectors.toList());
    }

    /**
     * Decides whether cached discovery metadata can be reused as-is or must restore local PMode,
     * required certificates or the lookup URL. FINAL_RECIPIENT puts the discovered identity in To,
     * not the internal party name, and revalidates a matching static receiver. A positive result
     * requests configuration restoration; it does not necessarily imply a new SMP HTTP request.
     */
    protected DynamicDiscoveryCheckResult checkIfDynamicDiscoveryShouldBePerformed(final UserMessage userMessage,
                                                                                   Collection<eu.domibus.common.model.configuration.Process> foundProcesses,
                                                                                   DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        DynamicDiscoveryCheckResult result = new DynamicDiscoveryCheckResult();
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            getRequiredDynamicDiscoveryIdentifierValue(userMessage, dynamicDiscoveryValueSource);
        }
        String dynamicDiscoveryLookupCacheKey = dynamicDiscoveryService.getLookupKeyCacheKeyForDynamicDiscovery(userMessage, dynamicDiscoveryValueSource);
        result.setDynamicDiscoveryLookupCacheKey(dynamicDiscoveryLookupCacheKey);
        result.setDynamicDiscoveryValueSource(dynamicDiscoveryValueSource);

        EndpointInfo endpointInfo = (EndpointInfo) domibusLocalCacheService.getEntryFromCache(DYNAMIC_DISCOVERY_ENDPOINT, dynamicDiscoveryLookupCacheKey);
        result.setEndpointInfo(endpointInfo);

        //final recipient or party to was not previously discovered
        if (endpointInfo == null) {
            LOG.debug("Dynamic discovery will be performed: could not find EndpointInfo in the cache using lookup key key [{}]", dynamicDiscoveryLookupCacheKey);
            result.setPerformDynamicDiscovery(true);
            return result;
        }
        final PartyEndpointInfo partyEndpointInfo = getPartyEndpointInfo(endpointInfo, userMessage.getMessageId());
        result.setPartyEndpointInfo(partyEndpointInfo);

        final PartyId discoveredIdentity = getPartyToIdForDynamicDiscovery(dynamicDiscoveryValueSource,
                partyEndpointInfo.getCertificateCn(), userMessage);
        final Party pmodeReceiverParty = findEligibleReceiverByIdentity(foundProcesses, discoveredIdentity);
        result.setPmodeReceiverParty(pmodeReceiverParty);

        //receiver party was not found in the Pmode receiver parties; it could be that the Pmode was overridden after the final recipient was discovered
        if (pmodeReceiverParty == null) {
            LOG.debug("Dynamic discovery will be performed: no eligible party for identifier [{}] and type [{}] in processes [{}]", discoveredIdentity.getValue(), discoveredIdentity.getType(), getProcessNames(foundProcesses));
            result.setPerformDynamicDiscovery(true);
            return result;
        }

        // Resolve the leg using the discovered To PartyId/type, not the internal party name.
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            addPartyToInUserMessage(userMessage, discoveredIdentity);
        }
        final MessageExchangeConfiguration exchangeConfig = resolveSendingPushExchangeConfiguration(userMessage);
        final SecurityProfileConfiguration securityProfileConfiguration = resolveSendingSecurityProfile(exchangeConfig);
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup() && !pmodeReceiverParty.isDynamic()) {
            endpointValidator.validateStaticReceiver(pmodeReceiverParty, endpointInfo, partyEndpointInfo, securityProfileConfiguration, userMessage.getMessageId());
        }
        final String missingAlias = endpointValidator.findMissingReceiverCertificateAlias(pmodeReceiverParty, securityProfileConfiguration, userMessage.getMessageId());
        if (missingAlias != null) {
            LOG.debug("Dynamic discovery restoration is required: certificate alias [{}] is missing for receiver party [{}]", missingAlias, pmodeReceiverParty.getName());
            result.setPerformDynamicDiscovery(true);
            return result;
        }
        if (StringUtils.isBlank(dynamicDiscoveryLookupService.getEndpointURL(userMessage, pmodeReceiverParty.getName(), dynamicDiscoveryValueSource))) {
            LOG.debug("Dynamic discovery restoration is required: lookup URL missing for receiver [{}] and source [{}]", pmodeReceiverParty.getName(), dynamicDiscoveryValueSource);
            result.setPerformDynamicDiscovery(true);
            return result;
        }
        LOG.debug("Dynamic discovery will be skipped: found all details in cache/pmode/truststore/lookup");
        result.setPerformDynamicDiscovery(false);
        return result;
    }

    /**
     * Resolves the actual PUSH leg and receiver through the superclass without re-entering DDC.
     * Used after the To PartyId/type is known so certificate checks use the same exchange as sending.
     */
    private MessageExchangeConfiguration resolveSendingPushExchangeConfiguration(UserMessage userMessage) throws EbMS3Exception {
        // SMP receiver lookup is a sending PUSH path. Avoid re-entering dynamic discovery.
        return super.findUserMessageExchangeContext(userMessage, MSHRole.SENDING, ProcessingType.PUSH,
                null /* securityProfile */, false /* beforeDynamicDiscovery */);
    }

    /**
     * Resolves internal party/leg references and delegates profile precedence to the service shared
     * with AbstractUserMessageSender. Keeps discovery's EBMS:0010 mapping for unavailable security
     * configuration instead of duplicating the sender's profile-selection rules.
     */
    private SecurityProfileConfiguration resolveSendingSecurityProfile(MessageExchangeConfiguration exchangeConfig) throws EbMS3Exception {
        try {
            final Party receiverParty = getPartyByName(exchangeConfig.getReceiverParty());
            final LegConfiguration legConfiguration = getLegConfigurationByName(exchangeConfig.getLeg());
            return securityProfileProvider.getSecurityProfileConfigurationForSending(legConfiguration, receiverParty);
        } catch (final SecurityProfileException | NullPointerException e) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("No security configuration found")
                    .mshRole(MSHRole.SENDING)
                    .cause(e)
                    .build();
        }
    }

    /**
     * Resolves SMP metadata (possibly from cache), keeps the To PartyId/type separate from the internal
     * party name, and registers/updates the receiver. A FINAL_RECIPIENT match with a static party is
     * compared before registration and skips certificate writes when equivalent. Dynamic receivers
     * use validated profile/purpose aliases; listeners receive the real URL, internal name and source key.
     * This coordinates separate PMode, store and lookup operations; it does not guarantee rollback
     * of all preceding mutations if a later operation fails.
     *
     * @param lookupCacheKey cached key matches the key for lookup data
     * @param userMessage    lookupAndUpdateConfigurationForToPartyId   - user message which triggered the dynamic discovery search
     * @throws EbMS3Exception
     */
    public void lookupAndUpdateConfigurationForToPartyId(String lookupCacheKey, UserMessage userMessage, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        //we look up in SMP based on the combination of (domain, participantId, participantIdScheme, action, serviceValue, serviceType)
        //if the lookup was previously done, it is retrieved from cache
        //cache is domain specific
        EndpointInfo endpointInfo = performSmpLookup(lookupCacheKey, userMessage, dynamicDiscoveryValueSource);
        LOG.debug("Found endpoint [{}]. Configuring PMode and truststore", endpointInfo.getAddress());

        //extract the party information from the Endpoint eg X509 certificate, cn, endpoint URL
        final PartyEndpointInfo partyEndpointInfo = getPartyEndpointInfo(endpointInfo, userMessage.getMessageId());

        final X509Certificate signatureX509Certificate = partyEndpointInfo.getSignatureX509Certificate();
        final String certificateCn = partyEndpointInfo.getCertificateCn();

        //FINAL_RECIPIENT derives PartyId from the certificate CN; PARTY_TO keeps the submitted identity
        final PartyId receiverParty = getPartyToIdForDynamicDiscovery(dynamicDiscoveryValueSource, certificateCn, userMessage);

        //we add the partyTo in the UserMessage only when using the final recipient
        //when using the partyTo, the user should have already provided it in the UserMessage
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            addPartyToInUserMessage(userMessage, receiverParty);
        }

        final Party existingReceiver = findPartyByIdentifierAndType(receiverParty.getValue(), receiverParty.getType());
        final boolean reuseStaticReceiver = dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()
                && existingReceiver != null && !existingReceiver.isDynamic();
        if (reuseStaticReceiver) {
            // A dynamic responder process can resolve an existing static receiver before adding associations.
            final MessageExchangeConfiguration staticExchange = resolveSendingPushExchangeConfiguration(userMessage);
            endpointValidator.validateStaticReceiver(existingReceiver, endpointInfo, partyEndpointInfo,
                    resolveSendingSecurityProfile(staticExchange), userMessage.getMessageId());
        }

        //update party in the Pmode with the latest discovered values; synchronized
        final String partyType = receiverParty.getType();
        synchronizedCall(() -> addReceiverPartyInPush(userMessage, partyEndpointInfo, receiverParty));

        final MessageExchangeConfiguration exchangeConfig = resolveSendingPushExchangeConfiguration(userMessage);
        final String receiverPartyName = exchangeConfig.getReceiverParty();
        LOG.debug("Using resolved PMode receiver name [{}] for discovered PartyId [{}] and type [{}]",
                receiverPartyName, receiverParty.getValue(), partyType);

        //save the final recipient value and URL in the database
        final String finalRecipientValue = userMessageServiceHelper.getFinalRecipientValue(userMessage);
        final String receiverURL = endpointInfo.getAddress();
        Collection<Process> processCandidates = getCandidateProcesses(userMessage, ProcessingType.PUSH, MSHRole.SENDING);
        final List<String> partyProcessNames = getProcessNames(processCandidates);

        //we add the certificate in the Domibus truststore, domain specific
        //save certificate in the truststore using synchronization
        if (reuseStaticReceiver) {
            LOG.debug("Skipping SMP certificate writes for reused static receiver [{}]", receiverPartyName);
        } else {
            final SecurityProfileConfiguration sendingSecurityProfile = resolveSendingSecurityProfile(exchangeConfig);
            certificateStoreService.addInTruststoreCertificatesReceivedFromSmp(sendingSecurityProfile,
                    signatureX509Certificate, receiverPartyName, endpointInfo.getCertificates());
        }

        if (CollectionUtils.isNotEmpty(pModeEventListeners)) {
            //we call the PMode event listeners
            pModeEventListeners.stream().forEach(pModeEventListener -> {
                try {
                    LOG.debug("Notifying listener [{}] for event afterDynamicDiscoveryLookup", pModeEventListener.getName());
                    pModeEventListener.afterDynamicDiscoveryLookup(finalRecipientValue, receiverURL, receiverPartyName, partyType, partyProcessNames, certificateCn, signatureX509Certificate, dynamicDiscoveryValueSource, lookupCacheKey);
                } catch (Exception e) {
                    LOG.error("Error in PMode event listener [{}]: afterDynamicDiscoveryLookup", pModeEventListener.getName(), e);
                }
            });
        }
    }

    /**
     * Checks the resolved name and certificate aliases before PUSH registration, then applies the
     * discovered endpoint/profile. Adds the triggering message ID to registration errors so the
     * resulting AS4 error can be correlated; invocation is serialized by the caller's existing mechanism.
     */
    private void addReceiverPartyInPush(UserMessage userMessage, PartyEndpointInfo partyEndpointInfo, PartyId receiverPartyId) throws EbMS3Exception {
        try {
            validateReceiverRegistration(userMessage, partyEndpointInfo, receiverPartyId);
            addReceiverParty(ProcessingType.PUSH, userMessage, receiverPartyId.getValue(), receiverPartyId.getType(), partyEndpointInfo.getEndpointUrl(), partyEndpointInfo.getSecurityProfile());
        } catch (EbMS3Exception e) {
            e.setRefToMessageId(userMessage.getMessageId());
            LOG.debug("Receiver registration rejected for message [{}] and PartyId [{}]", userMessage.getMessageId(), receiverPartyId.getValue(), e);
            throw e;
        }
    }

    /**
     * Finds or restores the party by PartyId/type and checks its certificate aliases under the discovered
     * profile before registration writes. Existing static parties skip these alias-write checks
     * because their entries must not be replaced. Resolution may restore a persisted dynamic party;
     * this method can therefore change the loaded PMode even though it performs validation.
     */
    private void validateReceiverRegistration(UserMessage userMessage, PartyEndpointInfo partyEndpointInfo, PartyId receiverPartyId) throws EbMS3Exception {
        final Party existingReceiver = resolveOrRestorePartyForDynamicRegistration(receiverPartyId.getValue(), receiverPartyId.getType());
        if (existingReceiver == null || existingReceiver.isDynamic()) {
            final String partyName = resolveDynamicPartyName(existingReceiver, receiverPartyId.getValue(), receiverPartyId.getType());
            // Discovery always supplies the profile assigned to the receiver; it takes precedence over leg/domain selection.
            final SecurityProfileConfiguration configuration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(partyEndpointInfo.getSecurityProfile());
            endpointValidator.validateDiscoveryWrites(partyName, configuration, existingReceiver != null, userMessage.getMessageId());
        } else {
            LOG.debug("No discovery alias writes for reused static receiver [{}]", existingReceiver.getName());
        }
    }

    private void addReceiverPartyInPull(UserMessage userMessage, PartyId partyId) throws EbMS3Exception {
        if (partyId == null) {
            LOG.warn("No partyId found in the UserMessage [{}], skipping adding the receiver party in the PMode for PULL processing type", userMessage.getMessageId());
            return;
        }
        addReceiverParty(ProcessingType.PULL, userMessage, partyId.getValue(), partyId.getType(), null, null);
    }

    /**
     * Registers/reuses the receiver by PartyId/type, adds missing candidate responder associations
     * and invokes dynamic persistence/signaling. Receives PartyId/type separately from the generated
     * internal name. A static receiver keeps its configured fields and process associations.
     */
    private void addReceiverParty(ProcessingType processingType, UserMessage userMessage, String partyIdentifier, String partyType,
                                  String partyEndpointUrl, String partySecurityProfile) throws EbMS3Exception {
        Collection<Process> processes = getCandidateProcesses(userMessage, processingType, MSHRole.SENDING);

        Party party = createOrUpdatePartyForMessage(userMessage, partyIdentifier, partyType, partyEndpointUrl, partySecurityProfile);
        if (!party.isDynamic()) {
            LOG.debug("Keeping configured process associations for static receiver [{}]", party.getName());
            return;
        }

        //party is added in the responder parties only if it doesn't exist; synchronized
        updateToPartyInPmodeResponderParties(processes, party);

        //we persist the newly added party so that it can be retrieved on any node
        persistAndSignal(party);
    }

    protected PartyEndpointInfo getPartyEndpointInfo(EndpointInfo endpointInfo, String messageId) throws EbMS3Exception {
        final X509Certificate signatureCertificate = certificateResolver.getSignatureCertificate(endpointInfo.getCertificates());
        if (signatureCertificate == null) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("Invalid endpoint metadata received from the dynamic discovery process.")
                    .refToMessageId(messageId)
                    .build();
        }
        //according to the SMP specification, we need to get the common name from the signature certificate
        final String certificateCn = getCommonNameFromCertificate(messageId, signatureCertificate);

        final String transportProfile = endpointInfo.getTransportProfile();
        final SecurityProfile securityProfileBasedOnTransportProfile = securityProfileProvider.getSecurityProfileBasedOnTransportProfile(transportProfile);
        if (securityProfileBasedOnTransportProfile == null) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("Could not determine the security profile based on transport profile [" + transportProfile + "]")
                    .refToMessageId(messageId)
                    .build();
        }

        return new PartyEndpointInfo(certificateCn, signatureCertificate, endpointInfo.getAddress(), securityProfileBasedOnTransportProfile.getCode());
    }

    protected PartyId getFromPartyId(UserMessage userMessage) throws EbMS3Exception {
        PartyId from = null;
        String messageId = getMessageId(userMessage);
        if (userMessage != null) {
            from = userMessageServiceHelper.getPartyFrom(userMessage);
        }
        if (from == null) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Invalid From party identifier")
                    .refToMessageId(messageId)
                    .build();
        }

        return from;
    }

    protected String getMessageId(UserMessage userMessage) {
        if (userMessage == null) {
            return null;
        }
        return userMessage.getMessageId();
    }

    /**
     * Wraps discovery registration with the triggering message ID on any ebMS error, preserving
     * correlation when a name/identity conflict prevents the message exchange.
     */
    private Party createOrUpdatePartyForMessage(UserMessage userMessage, String partyIdentifier, String partyType,
                                              String endpoint, String securityProfile) throws EbMS3Exception {
        try {
            return createOrUpdateParty(partyIdentifier, partyType, endpoint, securityProfile);
        } catch (EbMS3Exception e) {
            e.setRefToMessageId(userMessage.getMessageId());
            LOG.debug("Dynamic party registration failed for message [{}], identifier [{}] and type [{}]",
                    userMessage.getMessageId(), partyIdentifier, partyType, e);
            throw e;
        }
    }

    /**
     * Applies a discovery result by PartyId/type, never by treating a party name as its identity.
     * Reuses static configuration unchanged; updates a dynamic party or creates one with a generated
     * name after checking that no other party uses it. Existing names are retained. A null endpoint preserves the old one
     * or uses the existing placeholder for a new party. This is not the persisted-party restore path:
     * a fresh result supplies one PartyId/type pair and security profile, while restoration must preserve all stored fields.
     * Synchronization is on this provider instance, not a cross-node registration lock.
     */
    protected synchronized Party createOrUpdateParty(String partyIdentifier, String partyType, String endpoint, String securityProfile) throws EbMS3Exception {
        LOG.info("Update the configuration party with identifier [{}], type [{}], endpoint [{}] and security profile [{}]", partyIdentifier, partyType, endpoint, securityProfile);
        Party party = resolveOrRestorePartyForDynamicRegistration(partyIdentifier, partyType);
        final String partyName = resolveDynamicPartyName(party, partyIdentifier, partyType);
        if (party != null && !party.isDynamic()) {
            LOG.info("Party [{}] already exists as a static party with identifier [{}] and type [{}]; keeping the static configuration", party.getName(), partyIdentifier, partyType);
            return party;
        }

        // Register a type only after identity and name checks have succeeded.
        PartyIdType partyIdType = getOrAddPartyIdTypeInPmode(partyType);

        // set the new endpoint if exists, otherwise copy the old one if exists
        String newEndpoint = endpoint;
        if (newEndpoint == null) {
            newEndpoint = MSH_ENDPOINT;
            if (party != null && party.getEndpoint() != null) {
                newEndpoint = party.getEndpoint();
                LOG.debug("Setting the existing party endpoint from the Pmode [{}]", newEndpoint);
            }
        }
        LOG.debug("New endpoint is [{}]", newEndpoint);

        if (party != null) {
            LOG.debug("Party [{}] exists in the in-memory Pmode", party.getName());

            final Identifier identifier = new Identifier();
            identifier.setPartyId(partyIdentifier);
            identifier.setPartyIdType(partyIdType);

            applyDynamicPartyConfiguration(party, Collections.singletonList(identifier), newEndpoint, securityProfile);

            LOG.debug("Updated existing configuration party in the in-memory Pmode [{}]", party);

            return party;
        } else {
            //add the party in the pMode
            Party newParty = buildNewDynamicParty(partyName, partyIdentifier, partyIdType, newEndpoint, securityProfile);
            LOG.debug("Add new configuration party in the in-memory Pmode [{}]", newParty);
            doGetConfiguration().getBusinessProcesses().addParty(newParty);
            return newParty;
        }
    }

    /**
     * Finds a party with the requested PartyId/type in the loaded PMode: static first, then dynamic.
     * If none is found, checks the generated party name in PMode and the database. A persisted dynamic
     * party with that name and matching PartyId/type is restored, for example before another node's
     * add-party signal arrives. Rejects a name used by a static party or a different PartyId/type;
     * returns null when no party needs to be reused or restored. Does not reserve names atomically
     * across nodes or search database parties with other names by PartyId/type.
     */
    private Party resolveOrRestorePartyForDynamicRegistration(String partyIdentifier, String partyType) throws EbMS3Exception {
        final Party localParty = findPartyByIdentifierAndType(partyIdentifier, partyType);
        if (localParty != null) {
            LOG.debug("Resolved existing local party [{}] for dynamic registration", localParty.getName());
            return localParty;
        }

        final String generatedName = dynamicPartyNameGenerator.generatePartyName(partyIdentifier, partyType);
        validatePartyNameAvailable(generatedName, partyIdentifier, partyType);
        final DynamicParty persistedOwner = dynamicPartyDao.findAnyByName(generatedName);
        if (persistedOwner == null) {
            LOG.debug("Generated party name [{}] is also available in persistence", generatedName);
            return null;
        }
        if (BooleanUtils.isNotTrue(persistedOwner.isDynamic()) || !matchesPersistedIdentity(persistedOwner, partyIdentifier, partyType)) {
            LOG.error("Generated party name [{}] is occupied in persistence; refusing registration of PartyId [{}] and type [{}]",
                    generatedName, partyIdentifier, partyType);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Party name [" + generatedName + "] is already used in persistence by a static party or a different identity; requested PartyId ["
                            + partyIdentifier + "] and type [" + partyType + "]")
                    .build();
        }

        // Another node may have registered this dynamic party with the same PartyId/type before its cluster signal reaches us.
        // Restore its full configuration, including profile and credentials, instead of recreating it.
        enrichDynamicParty(persistedOwner, doGetConfiguration());
        LOG.debug("Restoring persisted dynamic party [{}] before registration", generatedName);
        return addDynamicParty(persistedOwner);
    }

    /** Checks the persisted party's identifiers using the existing PartyId/type comparison before reusing that party. */
    private boolean matchesPersistedIdentity(DynamicParty party, String partyIdentifier, String partyType) {
        for (DynamicIdentifier identifier : party.getIdentifiers()) {
            if (StringUtils.equalsIgnoreCase(partyIdentifier, identifier.getPartyId())
                    && isPartyIdTypeMatching(partyType, identifier.getPartyIdTypeValue())) {
                LOG.debug("Persisted party [{}] matches PartyId [{}] and type [{}]", party.getName(), partyIdentifier, partyType);
                return true;
            }
        }
        LOG.debug("Persisted party [{}] does not match PartyId [{}] and type [{}]", party.getName(), partyIdentifier, partyType);
        return false;
    }

    /** Retains existing party names; only new dynamic parties receive a generated name, checked against the loaded PMode. */
    private String resolveDynamicPartyName(Party existingParty, String partyIdentifier, String partyType) throws EbMS3Exception {
        if (existingParty != null) {
            LOG.debug("Retaining internal name [{}] for existing PartyId [{}] and type [{}]", existingParty.getName(), partyIdentifier, partyType);
            return existingParty.getName();
        }
        final String partyName = dynamicPartyNameGenerator.generatePartyName(partyIdentifier, partyType);
        validatePartyNameAvailable(partyName, partyIdentifier, partyType);
        return partyName;
    }

    /**
     * Rejects a name already used by a party in the loaded PMode. The caller first tries to reuse
     * a party with matching PartyId/type. Matching names alone must not allow another party to be
     * overwritten. The caller checks database parties separately; this method does not try another suffix.
     */
    protected void validatePartyNameAvailable(String partyName, String partyIdentifier, String partyIdentifierType) throws EbMS3Exception {
        final Party nameOwner = getPartyByName(partyName);
        if (nameOwner == null) {
            LOG.debug("Party name [{}] is available for dynamic registration", partyName);
            return;
        }
        LOG.error("Cannot register dynamic party with identifier [{}] and type [{}]: generated name [{}] is already occupied by party [{}] with dynamic status [{}]", partyIdentifier, partyIdentifierType, partyName, nameOwner.getName(), nameOwner.isDynamic());
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("Party name [" + partyName + "] is already used by a different identity; requested PartyId [" + partyIdentifier + "] and type [" + partyIdentifierType + "]")
                .build();
    }

    @Override
    protected List<DynamicParty> onBeforePModeUpdate(Configuration uploadedConfiguration) {
        List<DynamicParty> dynamicParties = dynamicPartyDao.findDynamicParties();
        if (CollectionUtils.isEmpty(dynamicParties)) {
            LOG.debug("No dynamic parties found in the database before updating pmode");
            return dynamicParties;
        }

        // Reject conflicting persisted identifiers before updatePModes writes the DB or refreshes memory.
        final List<DynamicParty> validatedDynamicParties = new ArrayList<>();
        for (DynamicParty dynamicParty : getDynamicPartiesToRestore(uploadedConfiguration, dynamicParties)) {
            validatePersistedPartyIdentifiers(dynamicParty);
            final Party matchingParty = findPartyByPersistedIdentifiers(dynamicParty, uploadedConfiguration.getBusinessProcesses().getParties());
            if (matchingParty != null && !matchingParty.isDynamic()) {
                LOG.debug("Static party [{}] will be retained instead of restoring dynamic party [{}]",
                        matchingParty.getName(), dynamicParty.getName());
                continue;
            }
            validateDistinctPersistedDynamicParty(dynamicParty, validatedDynamicParties);
            validatedDynamicParties.add(dynamicParty);
        }

        Configuration configuration = doGetConfiguration(); // existing in-memory configuration
        dynamicParties.forEach(dynamicParty -> enrichDynamicParty(dynamicParty, configuration));

        LOG.debug("Found [{}] dynamic parties in the database before updating pmode", dynamicParties.size());
        return dynamicParties;
    }

    @Override
    protected synchronized void onAfterPModeUpdate(final List<DynamicParty> allDynamicParties) {
        //take all dynamic parties re-add them to the db (including party identifiers and links to processes)
        if (CollectionUtils.isEmpty(allDynamicParties)) {
            LOG.debug("No dynamic parties retrieved from the database before updating pmode");
            return;
        }

        final Configuration conf = doGetConfiguration(); // from memory

        List<DynamicParty> dynamicPartiesToAdd = getDynamicPartiesToRestore(conf, allDynamicParties);

        if (CollectionUtils.isEmpty(dynamicPartiesToAdd)) {
            LOG.debug("No dynamic parties retrieved from the database need to be added back to the pmode");
            return;
        }
        LOG.debug("[{}] dynamic parties to be re-added after updating the pmode: [{}]", dynamicPartiesToAdd.size(), dynamicPartiesToAdd.stream().map(DynamicParty::getName).collect(Collectors.joining(", ")));

        // add the dynamic parties to the in-memory pmode:
        List<Party> addedParties = dynamicPartiesToAdd.stream()
                .map(dynamicParty -> addDynamicParty(dynamicParty))
                .collect(Collectors.toList());

        try {
            // add the dynamic parties to the db:
            addedParties.forEach(addedParty -> dynamicPartyDao.persistDynamicParty(conf, addedParty));
        } catch (PersistenceException | DataIntegrityViolationException e) {
            LOG.warn("Could not persist dynamic parties [{}]", addedParties, e);
        }
    }


    /**
     * Selects persisted dynamic parties for both pre-upload validation and restoration.
     * Preserves the existing rule that a static party with the same internal name replaces
     * the persisted dynamic party when a PMode is uploaded.
     */
    private List<DynamicParty> getDynamicPartiesToRestore(Configuration configuration, List<DynamicParty> dynamicParties) {
        final List<DynamicParty> partiesToRestore = new ArrayList<>();
        for (DynamicParty dynamicParty : dynamicParties) {
            if (isReplacedByStaticParty(configuration, dynamicParty)) {
                LOG.debug("Skipping restoration of dynamic party [{}]: uploaded PMode declares that name as static", dynamicParty.getName());
                continue;
            }
            partiesToRestore.add(dynamicParty);
        }
        return partiesToRestore;
    }

    private boolean isReplacedByStaticParty(Configuration configuration, DynamicParty dynamicParty) {
        for (Party party : configuration.getBusinessProcesses().getParties()) {
            if (!party.isDynamic() && StringUtils.equalsIgnoreCase(party.getName(), dynamicParty.getName())) {
                LOG.debug("Static party [{}] replaces the persisted dynamic party with the same name", party.getName());
                return true;
            }
        }
        LOG.debug("No static party replaces dynamic party [{}] by name", dynamicParty.getName());
        return false;
    }

    @Override
    public void addAlreadyPersistedParty(String partyName) {
        DynamicParty dynamicParty = dynamicPartyDao.findDynamicParty(partyName);
        if (dynamicParty == null) {
            LOG.warn("Dynamic party [{}] is no longer present in the database", partyName);
            return;
        }

        Configuration configuration = doGetConfiguration(); // existing in-memory configuration
        enrichDynamicParty(dynamicParty, configuration);

        addDynamicParty(dynamicParty);
    }

    /**
     * Restores persisted party fields separately from fresh discovery, then reattaches the recorded
     * initiator/responder associations to matching current processes without duplicate membership.
     * If the persisted PartyId/type resolves to a static party, keeps the process associations from
     * the loaded PMode instead of adding those recorded for the former dynamic party.
     * Used for reload and persisted-party propagation; no SMP lookup is performed.
     */
    private Party addDynamicParty(DynamicParty dynamicParty) {
        Configuration configuration = doGetConfiguration(); // existing in-memory configuration
        final Party configurationParty = restoreDynamicParty(dynamicParty);
        if (!configurationParty.isDynamic()) {
            LOG.debug("Keeping process associations of static party [{}]; skipping persisted associations of dynamic party [{}]",
                    configurationParty.getName(), dynamicParty.getName());
            return configurationParty;
        }

        // update the initiator and responder parties in the in-memory processes
        dynamicParty.getProcessNamesWherePartyIsInitiator().forEach(processName -> {
            Optional<Process> destProc = getProcessByName(configuration.getBusinessProcesses(), processName);
            destProc.ifPresent(process -> {
                if (partyIsInitiator(configurationParty, process)) {
                    LOG.debug("Party [{}] is already an initiator for process [{}]: no action", configurationParty, process);
                } else {
                    process.getInitiatorParties().add(configurationParty);
                }
            });
        });
        dynamicParty.getProcessNamesWherePartyIsResponder().forEach(processName -> {
            Optional<Process> destProc = getProcessByName(configuration.getBusinessProcesses(), processName);
            destProc.ifPresent(process -> {
                if (partyIsResponder(configurationParty, process)) {
                    LOG.debug("Party [{}] is already a responder for process [{}]: no action", configurationParty, process);
                } else {
                    process.getResponderParties().add(configurationParty);
                }
            });
        });

        return configurationParty;
    }

    /**
     * Restores a persisted dynamic party into the loaded PMode.
     * Preserves its internal name, all PartyId/type pairs and stored configuration.
     * Reuses a matching static party without modifying it; rejects conflicting
     * dynamic parties or party names before applying the stored configuration.
     * Unlike createOrUpdateParty, this method restores database values rather
     * than applying a new discovery result. addDynamicParty restores the
     * process associations afterwards.
     * For example, a persisted dynamic party named {@code dyn_disc_red_gw_7ae82bf55c923a4c}
     * with PartyId {@code red_gw} keeps both values after PMode reload; its name is not used
     * as a replacement PartyId.
     */
    private Party restoreDynamicParty(DynamicParty persistedParty) {
        validatePersistedPartyIdentifiers(persistedParty);

        final Party existingParty = findPartyByPersistedIdentifiers(persistedParty, findAllParties());
        if (existingParty != null && !existingParty.isDynamic()) {
            LOG.info("Dynamic party [{}] matches static party [{}] by identifier and type; keeping the static configuration",
                    persistedParty.getName(), existingParty.getName());
            return existingParty;
        }

        if (existingParty != null) {
            if (!StringUtils.equalsIgnoreCase(existingParty.getName(), persistedParty.getName())) {
                throw new ConfigurationException("Cannot restore dynamic party [" + persistedParty.getName()
                        + "]: its identifier and type are already used by dynamic party [" + existingParty.getName() + "]");
            }
            applyPersistedDynamicParty(persistedParty, existingParty);
            LOG.debug("Updated dynamic party [{}] from its persisted configuration", persistedParty.getName());
            return existingParty;
        }

        final Party nameOwner = getPartyByName(persistedParty.getName());
        if (nameOwner != null) {
            throw new ConfigurationException("Cannot restore dynamic party [" + persistedParty.getName()
                    + "]: its internal PMode name is already used by another party");
        }

        final Party restoredParty = new Party();
        applyPersistedDynamicParty(persistedParty, restoredParty);
        doGetConfiguration().getBusinessProcesses().addParty(restoredParty);
        LOG.debug("Restored dynamic party [{}] with identifiers [{}]", restoredParty.getName(), restoredParty.getIdentifiers());
        return restoredParty;
    }

    /** Rejects a persisted dynamic party without identifiers instead of deriving a PartyId from its name during reload. */
    private void validatePersistedPartyIdentifiers(DynamicParty persistedParty) {
        if (CollectionUtils.isEmpty(persistedParty.getIdentifiers())) {
            throw new ConfigurationException("Cannot restore dynamic party [" + persistedParty.getName() + "]: no identifier is persisted");
        }
    }

    /**
     * Rejects overlapping PartyId/type pairs between persisted dynamic parties before PMode upload
     * changes the database or active configuration. Checking only uploaded parties misses conflicts
     * between two dynamic parties that will both be restored afterwards. Parties replaced by a static
     * party are excluded by the caller, preserving the existing static-party reuse rule.
     */
    private void validateDistinctPersistedDynamicParty(DynamicParty persistedParty, List<DynamicParty> validatedParties) {
        for (DynamicIdentifier identifier : persistedParty.getIdentifiers()) {
            final DynamicParty matchingParty = findPersistedDynamicPartyByIdentifier(identifier, validatedParties);
            if (matchingParty == null) {
                LOG.debug("No other persisted dynamic party uses identifier [{}] and type [{}]",
                        identifier.getPartyId(), identifier.getPartyIdTypeValue());
                continue;
            }
            throw new ConfigurationException("Cannot restore dynamic party [" + persistedParty.getName()
                    + "]: identifier [" + identifier.getPartyId() + "] and type [" + identifier.getPartyIdTypeValue()
                    + "] are already used by persisted dynamic party [" + matchingParty.getName() + "]");
        }
    }

    /** Uses the same case-insensitive identifier and null/empty type comparison as PMode resolution. */
    private DynamicParty findPersistedDynamicPartyByIdentifier(DynamicIdentifier identifier, List<DynamicParty> parties) {
        for (DynamicParty party : parties) {
            for (DynamicIdentifier candidate : party.getIdentifiers()) {
                if (StringUtils.equalsIgnoreCase(identifier.getPartyId(), candidate.getPartyId())
                        && isPartyIdTypeMatching(identifier.getPartyIdTypeValue(), candidate.getPartyIdTypeValue())) {
                    LOG.debug("Persisted dynamic party [{}] uses identifier [{}] and type [{}]",
                            party.getName(), identifier.getPartyId(), identifier.getPartyIdTypeValue());
                    return party;
                }
            }
        }
        LOG.debug("No persisted dynamic party matches identifier [{}] and type [{}]",
                identifier.getPartyId(), identifier.getPartyIdTypeValue());
        return null;
    }

    /**
     * Finds a static or dynamic party in the supplied PMode parties by the persisted dynamic party's PartyId/type pairs.
     * Skips pairs with no match and returns null if none match. Rejects restoration if the matching pairs
     * refer to different parties, rather than combining their identifiers into one party.
     */
    private Party findPartyByPersistedIdentifiers(DynamicParty persistedParty, List<Party> parties) {
        Party matchingParty = null;
        for (DynamicIdentifier persistedIdentifier : persistedParty.getIdentifiers()) {
            final Party currentMatch = findPartyByIdentifierAndType(
                    parties, persistedIdentifier.getPartyId(), persistedIdentifier.getPartyIdTypeValue());
            if (currentMatch == null) {
                continue;
            }
            if (matchingParty != null && matchingParty != currentMatch) {
                throw new ConfigurationException("Cannot restore dynamic party [" + persistedParty.getName()
                        + "]: its persisted identifiers resolve to different parties");
            }
            matchingParty = currentMatch;
        }
        return matchingParty;
    }

    /**
     * Restores the stored internal name, all identifiers, endpoint, profile and credentials after
     * collision validation. Uses the shared dynamic-field assignment; a newly restored PMode object
     * receives current lifecycle timestamps, not a reconstructed historical creation timestamp.
     */
    private void applyPersistedDynamicParty(DynamicParty persistedParty, Party configurationParty) {
        configurationParty.setName(persistedParty.getName());
        applyDynamicPartyConfiguration(configurationParty, createConfigurationIdentifiers(persistedParty),
                persistedParty.getEndpoint(), persistedParty.getSecurityProfile());
        configurationParty.setUserName(persistedParty.getUserName());
        configurationParty.setPassword(persistedParty.getPassword());

        if (configurationParty.getCreationTime() == null) {
            configurationParty.setCreationTime(configurationParty.getModificationTime());
        }
    }

    /**
     * Centralizes field assignment shared by discovery create/update and persisted restoration.
     * Copies the identifier list, sets endpoint/profile/dynamic status and refreshes modification time.
     * Callers check PartyId/type and name conflicts, set the party name and credentials, and handle persistence.
     */
    private void applyDynamicPartyConfiguration(Party configurationParty, List<Identifier> identifiers,
                                                String endpoint, String securityProfile) {
        configurationParty.setIdentifiers(new ArrayList<>(identifiers));
        configurationParty.setEndpoint(endpoint);
        configurationParty.setSecurityProfile(securityProfile);
        configurationParty.setDynamic(true);
        configurationParty.setModificationTime(new Date());
    }

    /** Converts every persisted identifier to a PMode reference, registering missing types instead of dropping additional PartyId/type pairs. */
    private List<Identifier> createConfigurationIdentifiers(DynamicParty persistedParty) {
        final List<Identifier> identifiers = new ArrayList<>();
        for (DynamicIdentifier persistedIdentifier : persistedParty.getIdentifiers()) {
            final Identifier identifier = new Identifier();
            identifier.setPartyId(persistedIdentifier.getPartyId());
            identifier.setPartyIdType(getOrAddPartyIdTypeInPmode(persistedIdentifier.getPartyIdTypeValue()));
            identifiers.add(identifier);
        }
        return identifiers;
    }

    private void enrichDynamicParty(DynamicParty dynamicParty, Configuration configuration) {
        // enrich dynamic parties with names of linked processes:
        List<String> initiatorProcessNames = configuration.getBusinessProcesses().getProcesses().stream()
                .filter(process -> process.getInitiatorParties().stream()
                        .anyMatch(p -> p.getName().equalsIgnoreCase(dynamicParty.getName())) || dynamicParty.isInitiatorForProcess(process))
                .map(Process::getName)
                .collect(Collectors.toList());
        dynamicParty.setProcessNamesWherePartyIsInitiator(initiatorProcessNames);

        List<String> responderProcessNames = configuration.getBusinessProcesses().getProcesses().stream()
                .filter(process -> process.getResponderParties().stream()
                        .anyMatch(p -> p.getName().equalsIgnoreCase(dynamicParty.getName())) || dynamicParty.isResponderForProcess(process))
                .map(Process::getName)
                .collect(Collectors.toList());
        dynamicParty.setProcessNamesWherePartyIsResponder(responderProcessNames);
    }

    private Optional<Process> getProcessByName(BusinessProcesses processes, String processName) {
        return processes.getProcesses().stream()
                .filter(process -> StringUtils.equalsIgnoreCase(process.getName(), processName))
                .findAny();
    }

    private boolean partyIsInitiator(Party newParty, Process process) {
        return process.getInitiatorParties().stream().anyMatch(p -> p.getName().equals(newParty.getName()));
    }

    private boolean partyIsResponder(Party newParty, Process process) {
        return process.getInitiatorParties().stream().anyMatch(p -> p.getName().equals(newParty.getName()));
    }

    /**
     * Builds a new dynamic PMode party with separate internal name and wire identifier, using the
     * common field assignment. Does not add it to PMode or DB; the validated registration caller does that.
     */
    protected Party buildNewDynamicParty(String partyName, String partyIdentifier, PartyIdType configurationType, String endpoint, String securityProfile) {
        Party newConfigurationParty = new Party();
        final Identifier identifier = new Identifier();
        identifier.setPartyId(partyIdentifier);
        identifier.setPartyIdType(configurationType);

        newConfigurationParty.setName(partyName);
        applyDynamicPartyConfiguration(newConfigurationParty, Collections.singletonList(identifier), endpoint, securityProfile);
        newConfigurationParty.setCreationTime(newConfigurationParty.getModificationTime());

        return newConfigurationParty;
    }

    protected PartyIdType getOrAddPartyIdTypeInPmode(String partyType) {
        BusinessProcesses businessProcesses = doGetConfiguration().getBusinessProcesses();
        Set<PartyIdType> partyIdTypes = businessProcesses.getPartyIdTypes();
        if (partyIdTypes == null) {
            LOG.info("Empty partyIdTypes set");
            partyIdTypes = new HashSet<>();
        }

        PartyIdType partyIdType = null;
        for (final PartyIdType t : partyIdTypes) {
            if (StringUtils.equalsIgnoreCase(t.getValue(), partyType)) {
                LOG.debug("PartyIdType exists in the pmode [{}]", partyType);
                partyIdType = t;
            }
        }
        // add to partyIdType list
        if (partyIdType == null) {
            LOG.debug("Add new PartyIdType [{}]", partyType);
            partyIdType = new PartyIdType();
            partyIdType.setName(partyType);
            partyIdType.setValue(partyType);
            partyIdTypes.add(partyIdType);
            businessProcesses.setPartyIdTypes(partyIdTypes);

            this.dynamicPartyDao.persistDynamicPartyIdType(businessProcesses, partyIdType);
        }
        return partyIdType;
    }

    //party is added in the responder parties only if it doesn't exist
    protected synchronized void updateToPartyInPmodeResponderParties(Collection<eu.domibus.common.model.configuration.Process> candidates, Party configurationParty) {
        LOG.debug("Update Pmode processes->responderParties with party [{}]", configurationParty.getName());

        for (final Process candidate : candidates) {
            final Party responderParty = findResponderPartyInProcess(candidate, configurationParty.getName());
            if (responderParty == null) {
                LOG.info("Adding party [{}] in the process responder parties of candidate process [{}]", configurationParty.getName(), candidate.getName());
                candidate.getResponderParties().add(configurationParty);
            }
        }
    }

    /**
     * Replaces name-based discovery reuse: resolves PartyId/type first, then checks responder
     * eligibility through the existing process matcher. Returns null when no candidate permits the
     * resolved party; finding a party by PartyId/type must not bypass process restrictions.
     */
    protected Party findEligibleReceiverByIdentity(Collection<Process> candidates, PartyId identity) {
        final Party receiver = findPartyByIdentifierAndType(identity.getValue(), identity.getType());
        if (receiver == null) {
            LOG.debug("No receiver matches identifier [{}] and type [{}]", identity.getValue(), identity.getType());
            return null;
        }
        for (final Process candidate : candidates) {
            if (matchResponder(candidate, receiver.getName())) {
                LOG.debug("Resolved receiver [{}] by identity for process [{}]", receiver.getName(), candidate.getName());
                return receiver;
            }
        }
        LOG.debug("Receiver [{}] is not eligible for processes [{}]", receiver.getName(), getProcessNames(candidates));
        return null;
    }

    protected Party findResponderPartyInProcess(eu.domibus.common.model.configuration.Process process, String partyName) {
        for (final Party party : process.getResponderParties()) {
            if (StringUtils.equalsIgnoreCase(partyName, party.getName())) {
                LOG.debug("Party [{}] found as responder in process [{}]", partyName, process.getName());
                return party;
            }
        }

        return null;
    }

    protected synchronized void updateInitiatorPartiesInPmode(Collection<eu.domibus.common.model.configuration.Process> candidates, Party configurationParty) {
        LOG.debug("Update InitiatorParties in Pmode with party [{}] for [{}] candidate processes", configurationParty.getName(), candidates.size());
        for (final Process candidate : candidates) {
            boolean partyFound = false;
            for (final Party party : candidate.getInitiatorParties()) {
                if (StringUtils.equalsIgnoreCase(configurationParty.getName(), party.getName())) {
                    partyFound = true;
                    LOG.debug("Party [{}] already found as initiator in candidate process [{}]", party.getName(), candidate.getName());
                    break;
                }
            }
            if (!partyFound) {
                candidate.getInitiatorParties().add(configurationParty);
                LOG.info("Party [{}] added as initiator in candidate process [{}]", configurationParty.getName(), candidate.getName());
            }
        }
    }

    /**
     * Set partyTo in UserMessage
     */
    protected void addPartyToInUserMessage(UserMessage userMessage, PartyId receiverParty) {
        LOG.debug("Adding partyTo in the UserMessage [{}]", receiverParty);

        To toPartyInfo = userMessage.getPartyInfo().getTo();
        toPartyInfo.setToPartyId(receiverParty);
        if (toPartyInfo.getToRole() == null) {
            PartyRole partyRole = dynamicDiscoveryHelper.getDynamicPartyRole();
            LOG.debug("Adding partyTo role in the UserMessage [{}]", partyRole.getValue());
            toPartyInfo.setToRole(partyRole);
        }
    }

    /**
     * Resolves the receiver PartyId from the certificate CN for FINAL_RECIPIENT or from the submitted To for PARTY_TO.
     */
    private PartyId getPartyToIdForDynamicDiscovery(DynamicDiscoveryValueSource dynamicDiscoveryValueSource, String certificateCn, UserMessage userMessage) throws EbMS3Exception {
        String partyIdentifier = null;
        String partyType = null;
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            partyIdentifier = certificateCn;
            LOG.debug("DDC: using certificate common name [{}] as PartyId value", partyIdentifier);

            String configuredPartyType = dynamicDiscoveryService.getPartyIdType();
            LOG.debug("DDC: using configured party type [{}]", configuredPartyType);

            // double check not to add empty value as a type
            // because it is invalid by the oasis messaging  xsd
            if (StringUtils.isNotBlank(configuredPartyType)) {
                LOG.debug("DDC: using configured party type [{}]", configuredPartyType);
                partyType = configuredPartyType;
            }
        }
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            final PartyId partyTo = userMessageServiceHelper.getPartyTo(userMessage);
            if (partyTo == null) {
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                        .message("Could not find PartyTo in UserMessage")
                        .refToMessageId(userMessage.getMessageId())
                        .build();
            }
            partyIdentifier = partyTo.getValue();
            LOG.debug("DDC: using submitted To PartyId value [{}]", partyIdentifier);
            partyType = partyTo.getType();
            LOG.debug("DDC: using PartyTo type as party type [{}]", partyType);
        }

        final PartyId receiverParty = partyIdDictionaryService.findOrCreateParty(partyIdentifier, partyType);
        return receiverParty;
    }

    private String getCommonNameFromCertificate(String messageId, X509Certificate certificate) throws EbMS3Exception {
        try {
            //parse certificate for common name = toPartyId
            String cn = certificateService.extractCommonName(certificate);
            LOG.debug("Extracted the common name [{}]", cn);
            return cn;
        } catch (final InvalidNameException e) {
            LOG.error("Error while extracting CommonName from certificate", e);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                    .message("Error while extracting CommonName from certificate")
                    .refToMessageId(messageId)
                    .cause(e)
                    .build();
        }
    }

    protected EndpointInfo performSmpLookup(String lookupCacheKey, UserMessage userMessage, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) throws EbMS3Exception {
        final String dynamicDiscoveryIdentifierValue = getRequiredDynamicDiscoveryIdentifierValue(userMessage, dynamicDiscoveryValueSource);
        final String dynamicDiscoveryIdentifierType = getDynamicDiscoveryIdentifierType(userMessage, dynamicDiscoveryValueSource);
        LOG.info("Perform lookup by identifier type [{}] and value [{}]", dynamicDiscoveryIdentifierType, dynamicDiscoveryIdentifierValue);

        //lookup sml/smp - result is cached
        final EndpointInfo endpoint = dynamicDiscoveryService.lookupInformation(lookupCacheKey, dynamicDiscoveryIdentifierValue,
                dynamicDiscoveryIdentifierType,
                userMessage.getActionValue(),
                userMessage.getService().getValue(),
                userMessage.getService().getType());

        // The SMP entries missing this info are not for the use of Domibus
        if (StringUtils.isEmpty(endpoint.getAddress()) || MapUtils.isEmpty(endpoint.getCertificates())) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("Invalid endpoint metadata received from the dynamic discovery process.")
                    .refToMessageId(userMessage.getMessageId())
                    .build();
        }
        LOG.debug("Lookup successful: [{}]", endpoint.getAddress());
        return endpoint;
    }

    /**
     * Resolves the required discovery input and preserves the existing correlated EBMS:0010 for
     * missing input. Shared by SMP lookup and PARTY_TO cache-key preparation, which must reject a
     * missing To PartyId before dereferencing it to build the key.
     */
    private String getRequiredDynamicDiscoveryIdentifierValue(UserMessage userMessage, DynamicDiscoveryValueSource source) throws EbMS3Exception {
        final String identifier = getDynamicDiscoveryIdentifierValue(userMessage, source);
        if (StringUtils.isNotBlank(identifier)) {
            LOG.debug("Required discovery identifier is present for source [{}]", source);
            return identifier;
        }
        String errorMessage = "Dynamic discovery processes found for message but finalRecipient information is missing in messageProperties.";
        if (source != null && source.isPartyToLookup()) {
            errorMessage = "Dynamic discovery process found and lookup source is set to [PARTY_TO] but PartyTo is missing.";
        }
        LOG.debug("Rejecting discovery for message [{}]: [{}]", userMessage.getMessageId(), errorMessage);
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                .message(errorMessage)
                .refToMessageId(userMessage.getMessageId())
                .build();
    }

    protected String getDynamicDiscoveryIdentifierValue(UserMessage userMessage, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            final String finalRecipientValue = userMessageServiceHelper.getFinalRecipientValue(userMessage);
            LOG.debug("Dynamic discovery identifier for FINAL_RECIPIENT: [{}]", finalRecipientValue);
            return finalRecipientValue;
        }
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            final String toParty = userMessage.getPartyInfo().getToParty();
            LOG.debug("Dynamic discovery identifier for PARTY_TO: [{}]", toParty);
            return toParty;
        }
        LOG.error("Dynamic discovery identifier is not supported for value source [{}]", dynamicDiscoveryValueSource);
        return null;
    }

    protected String getDynamicDiscoveryIdentifierType(UserMessage userMessage, DynamicDiscoveryValueSource dynamicDiscoveryValueSource) {
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isFinalRecipientLookup()) {
            final String finalRecipientType = userMessageServiceHelper.getFinalRecipientType(userMessage);
            LOG.debug("Dynamic discovery identifier type for FINAL_RECIPIENT: [{}]", finalRecipientType);
            return finalRecipientType;
        }
        if (dynamicDiscoveryValueSource != null && dynamicDiscoveryValueSource.isPartyToLookup()) {
            PartyId partyTo = userMessageServiceHelper.getPartyTo(userMessage);
            if (partyTo == null) {
                LOG.warn("Could not find PartyTo in UserMessage");
                return null;
            }
            final String toPartyType = partyTo.getType();
            LOG.debug("Dynamic discovery identifier type for PARTY_TO: [{}]", toPartyType);
            return toPartyType;
        }
        LOG.error("Dynamic discovery type is not supported for value source [{}]", dynamicDiscoveryValueSource);
        return null;
    }

    /*
     * Check all dynamic processes to find candidates for dynamic discovery lookup.
     */
    protected Collection<eu.domibus.common.model.configuration.Process> findDynamicCandidateProcesses(UserMessage userMessage,
                                                                                                      ProcessingType processingType, final MSHRole mshRole) {
        LOG.debug("Finding dynamic candidate processes for msh role [{}]", mshRole);
        Collection<eu.domibus.common.model.configuration.Process> candidates = new HashSet<>();
        Collection<eu.domibus.common.model.configuration.Process> processes = getDynamicProcesses(processingType, mshRole);
        LOG.debug("[{}] dynamic processes for msh role [{}]", CollectionUtils.size(processes), mshRole);

        for (final Process process : processes) {
            if (matchDynamicProcess(process, mshRole)) {
                LOG.debug("Dynamic process matched: [{}] [{}]", process.getName(), mshRole);
                for (final LegConfiguration legConfiguration : process.getLegs()) {
                    if (StringUtils.equalsIgnoreCase(legConfiguration.getService().getValue(), userMessage.getService().getValue()) &&
                            StringUtils.equalsIgnoreCase(legConfiguration.getAction().getValue(), userMessage.getActionValue())) {
                        LOG.debug("Leg [{}] of process [{}] matched, adding process.", legConfiguration.getName(), process.getName());
                        candidates.add(process); // this is a set, so the process is only added once, event if multiple legs happen to match
                    }
                }
            }
        }

        return candidates;
    }

    /*
     * On the receiving, the initiator is unknown, on the sending side the responder is unknown.
     */
    protected boolean matchDynamicProcess(final Process process, MSHRole mshRole) {
        if (MSHRole.RECEIVING.equals(mshRole)) {
            boolean match = process.isDynamicInitiator() || process.getInitiatorParties().contains(this.doGetConfiguration().getParty());
            LOG.debug("Process [{}] dynamic match for receiving role: [{}]", process.getName(), match);
            return match;
        } else { // MSHRole.SENDING
            boolean match = process.isDynamicResponder() || process.getResponderParties().contains(this.doGetConfiguration().getParty());
            LOG.debug("Process [{}] dynamic match for sending role: [{}]", process.getName(), match);
            return match;
        }
    }

    public DynamicDiscoveryService getDynamicDiscoveryService() {
        return dynamicDiscoveryService;
    }


}
