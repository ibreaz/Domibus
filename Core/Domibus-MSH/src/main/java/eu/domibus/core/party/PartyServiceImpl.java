package eu.domibus.core.party;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.ebms3.Ebms3Constants;
import eu.domibus.api.ebms3.MessageExchangePattern;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.party.Party;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pki.CertificateEntry;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.message.dictionary.PartyIdDao;
import eu.domibus.core.multitenancy.lock.SynchronizedTransactionService;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.provider.ConfigurationLockContainer;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryCertificateCleanupService;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupDao;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.messaging.XmlProcessingException;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_FILE_UPLOAD_MAX_SIZE;
import static java.util.stream.Collectors.*;

/**
 * @author Thomas Dussart
 * @author Ion Perpegel
 * @since 4.0
 */
@Service
// TODO class too large, better to split it
public class PartyServiceImpl implements PartyService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartyServiceImpl.class);
    private static final Predicate<Party> DEFAULT_PREDICATE = condition -> true;

    public static final String EXCEPTION_CANNOT_DELETE_PARTY_CURRENT_SYSTEM = "Cannot delete the party describing the current system.";

    private final PartyCoreMapper partyConverter;
    private final PModeProvider pModeProvider;
    protected final MultiDomainCryptoService multiDomainCertificateProvider;
    protected final DomainContextProvider domainProvider;
    protected final CertificateService certificateService;
    final PModeValidationHelper pModeValidationHelper;
    protected final DomibusPropertyProvider domibusPropertyProvider;
    private final PartyCoreMapper partyCoreMapper;
    private final PartyIdDao partyIdDao;
    protected final ConfigurationDAO configurationDAO;
    protected final DynamicPartyDao dynamicPartyDao;
    protected final DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;
    protected final SignalService signalService;
    private final DynamicDiscoveryCertificateCleanupService dynamicDiscoveryCertificateCleanupService;
    private final SynchronizedTransactionService synchronizedTransactionService;
    private final DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    public PartyServiceImpl(PartyCoreMapper partyConverter, PModeProvider pModeProvider,
                            MultiDomainCryptoService multiDomainCertificateProvider, DomainContextProvider domainProvider,
                            CertificateService certificateService, PModeValidationHelper pModeValidationHelper,
                            DomibusPropertyProvider domibusPropertyProvider, PartyCoreMapper partyCoreMapper, PartyIdDao partyIdDao,
                            ConfigurationDAO configurationDAO, DynamicPartyDao dynamicPartyDao,
                            DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao, SignalService signalService,
                            DynamicDiscoveryCertificateCleanupService dynamicDiscoveryCertificateCleanupService,
                            SynchronizedTransactionService synchronizedTransactionService, DynamicDiscoveryLookupService dynamicDiscoveryLookupService) {
        this.partyConverter = partyConverter;
        this.pModeProvider = pModeProvider;
        this.multiDomainCertificateProvider = multiDomainCertificateProvider;
        this.domainProvider = domainProvider;
        this.certificateService = certificateService;
        this.pModeValidationHelper = pModeValidationHelper;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.partyCoreMapper = partyCoreMapper;
        this.partyIdDao = partyIdDao;
        this.configurationDAO = configurationDAO;
        this.dynamicPartyDao = dynamicPartyDao;
        this.dynamicDiscoveryLookupDao = dynamicDiscoveryLookupDao;
        this.signalService = signalService;
        this.dynamicDiscoveryCertificateCleanupService = dynamicDiscoveryCertificateCleanupService;
        this.synchronizedTransactionService = synchronizedTransactionService;
        this.dynamicDiscoveryLookupService = dynamicDiscoveryLookupService;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<Party> getParties(final String name,
                                  final Boolean dynamic,
                                  final String endPoint,
                                  final String partyId,
                                  final String processName,
                                  final int pageStart,
                                  final int pageSize) {

        final Predicate<Party> searchPredicate = getSearchPredicate(name, dynamic, endPoint, partyId, processName);
        return linkPartyAndProcesses().
                stream().
                filter(searchPredicate).
                skip(pageStart).
                limit(pageSize).
                collect(Collectors.toList());

    }

    @Override
    public Party getGatewayParty() {
        return partyCoreMapper.configurationPartyToParty(pModeProvider.getGatewayParty());
    }


    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public String getGatewayPartyIdentifier() {
        String result = null;
        eu.domibus.common.model.configuration.Party gatewayParty = pModeProvider.getGatewayParty();
        // return the first identifier
        if (!gatewayParty.getIdentifiers().isEmpty()) {
            result = gatewayParty.getIdentifiers().iterator().next().getPartyId();
        }
        return result;
    }

    @Override
    @Transactional
    public List<String> getGatewayPartyIdentifiers() {
        String result = null;
        eu.domibus.common.model.configuration.Party gatewayParty = pModeProvider.getGatewayParty();
        return gatewayParty.getIdentifiers().stream()
                .map(Identifier::getPartyId)
                .collect(toList());
    }

    @Override
    public PartyId getPartyIdByValue(String value) {
        eu.domibus.common.model.configuration.Party party = pModeProvider.getPartyByIdentifier(value);
        if (party == null) {
            LOG.debug("Party with identifier [{}] not found in pMode", value);
            return null;
        }

        Identifier identifier = party.getIdentifiers().stream()
                .filter(identif -> StringUtils.equalsIgnoreCase(identif.getPartyId(), value))
                .findFirst().orElse(null);
        if (identifier == null) {
            LOG.debug("Party identifier [{}] not found in pMode", value);
            return null;
        }

        PartyId partyId = partyIdDao.findExistingPartyId(identifier.getPartyId(),
                identifier.getPartyIdType() == null ? null : identifier.getPartyIdType().getValue());
        if (partyId == null) {
            LOG.debug("Party with value [{}] and type [{}] not found in dictionary", value,
                    identifier.getPartyIdType() == null ? null : identifier.getPartyIdType().getValue());
            return null;
        }

        return partyId;
    }

    @Override
    public synchronized void addDynamicParty(String partyName) {
        pModeProvider.addAlreadyPersistedParty(partyName);
    }

    /**
     * In the actual configuration the link between parties and processes exists from process to party.
     * We need to reverse this association, we want to have a relation party -&gt; process I am involved in as a responder
     * or initiator.
     *
     * @return a list of party linked with their processes.
     */
    protected List<Party> linkPartyAndProcesses() {

        //Retrieve all party entities.
        List<eu.domibus.common.model.configuration.Party> allParties;
        try {
            allParties = pModeProvider.findAllParties();
        } catch (IllegalStateException e) {
            LOG.trace("findAllParties thrown exception: ", e);
            return new ArrayList<>();
        }

        if (LOG.isDebugEnabled()) {
            LOG.debug("Linking party and processes for following parties: ");
            allParties.forEach(party -> LOG.debug("      Party [{}]", party));
        }

        //create a new Party to live outside the service per existing party entity in the pmode.
        List<Party> parties = partyConverter.configurationPartyListToPartyList(allParties);

        //transform parties to map for convenience.
        final Map<String, Party> partyMapByName =
                parties.stream().
                        collect(collectingAndThen(toMap(Party::getName, Function.identity()), ImmutableMap::copyOf));

        //retrieve all existing processes in the pmode.
        final List<Process> allProcesses =
                pModeProvider.findAllProcesses().stream().collect(collectingAndThen(toList(), ImmutableList::copyOf));

        if (LOG.isDebugEnabled()) {
            LOG.debug("Finding all processes in the pMode: ");
            allProcesses.forEach(process -> LOG.debug("[{}]", process));
        }

        linkProcessWithPartyAsInitiator(partyMapByName, allProcesses);

        linkProcessWithPartyAsResponder(partyMapByName, allProcesses);

        if (LOG.isDebugEnabled()) {
            LOG.debug("Finding all parties with initiators and responders: ");
            parties.forEach(party -> printPartyProcesses(party));
        }

        return parties;
    }

    private List<MessageExchangePattern> getPushMeps() {
        List<MessageExchangePattern> meps = new ArrayList<>();
        meps.add(MessageExchangePattern.ONE_WAY_PUSH);
        meps.add(MessageExchangePattern.TWO_WAY_PUSH_PUSH);
        meps.add(MessageExchangePattern.TWO_WAY_PUSH_PULL);
        meps.add(MessageExchangePattern.TWO_WAY_PULL_PUSH);
        return meps;
    }

    private List<MessageExchangePattern> getPullMeps() {
        List<MessageExchangePattern> meps = new ArrayList<>();
        meps.add(MessageExchangePattern.ONE_WAY_PULL);
        return meps;
    }

    protected void printPartyProcesses(Party party) {
        LOG.debug("Party [{}]", party);
        if (party == null) {
            return;
        }

        if (party.getProcessesWithPartyAsInitiator() != null) {
            LOG.debug("     initiator processes: ");
            party.getProcessesWithPartyAsInitiator().forEach(process -> LOG.debug("[{}]", process));
        }
        if (party.getProcessesWithPartyAsResponder() != null) {
            LOG.debug("     responder processes: ");
            party.getProcessesWithPartyAsResponder().forEach(process -> LOG.debug("[{}]", process));
        }
    }

    protected void linkProcessWithPartyAsInitiator(final Map<String, Party> partyMapByName, final List<Process> allProcesses) {
        allProcesses.forEach(
                processEntity -> {
                    //loop process initiators.
                    processEntity.getInitiatorParties().forEach(partyEntity -> {
                                Party party = partyMapByName.get(partyEntity.getName());
                                eu.domibus.api.process.Process process = partyConverter.processToProcessAPI(processEntity);
                                //add the processes for which this party is initiator.
                                party.addProcessesWithPartyAsInitiator(process);
                            }
                    );
                }
        );
    }

    protected void linkProcessWithPartyAsResponder(final Map<String, Party> partyMapByName, final List<Process> allProcesses) {
        allProcesses.forEach(
                processEntity -> {
                    //loop process responder.
                    processEntity.getResponderParties().forEach(partyEntity -> {
                                Party party = partyMapByName.get(partyEntity.getName());
                                eu.domibus.api.process.Process process = partyConverter.processToProcessAPI(processEntity);
                                //add the processes for which this party is responder.
                                party.addprocessesWithPartyAsResponder(process);
                            }
                    );
                }
        );
    }

    protected Predicate<Party> getSearchPredicate(String name, Boolean dynamic, String endPoint, String partyId, String processName) {
        return namePredicate(name).
                and(dynamicPredicate(dynamic)).
                and(endPointPredicate(endPoint)).
                and(partyIdPredicate(partyId)).
                and(processPredicate(processName));
    }

    protected Predicate<Party> namePredicate(final String name) {

        if (StringUtils.isNotEmpty(name)) {
            LOG.debug("create name predicate for [{}]", name);
            return party -> StringUtils.equalsIgnoreCase(party.getName(), name.toUpperCase());
        }
        return DEFAULT_PREDICATE;

    }

    protected Predicate<Party> dynamicPredicate(final Boolean dynamic) {
        if (dynamic == null) {
            return DEFAULT_PREDICATE;
        }
        LOG.debug("create dynamic predicate for [{}]", dynamic);
        return party -> party.isDynamic() == dynamic;
    }

    protected Predicate<Party> endPointPredicate(final String endPoint) {
        if (StringUtils.isNotEmpty(endPoint)) {
            LOG.debug("create endPoint predicate for [{}]", endPoint);
            return party ->
                    StringUtils.equalsIgnoreCase(party.getEndpoint(), endPoint.toUpperCase());
        }
        return DEFAULT_PREDICATE;
    }

    protected Predicate<Party> partyIdPredicate(final String partyId) {
        //Search in the list of partyId to find one that match the search criteria.
        if (StringUtils.isNotEmpty(partyId)) {
            LOG.debug("create partyId predicate for [{}]", partyId);
            return
                    party -> {
                        long count = party.getIdentifiers().stream().
                                filter(identifier -> StringUtils.equalsIgnoreCase(identifier.getPartyId(), partyId)).count();
                        return count > 0;
                    };
        }
        return DEFAULT_PREDICATE;
    }

    protected Predicate<Party> processPredicate(final String processName) {
        //Search in the list of process for which this party is initiator and the one for which this party is a responder.
        if (StringUtils.isNotEmpty(processName)) {
            LOG.debug("create process predicate for [{}]", processName);
            return
                    party -> {
                        long count = party.getProcessesWithPartyAsInitiator().stream().
                                filter(process -> StringUtils.equalsIgnoreCase(process.getName(), processName)).count();
                        count += party.getProcessesWithPartyAsResponder().stream().
                                filter(process -> StringUtils.equalsIgnoreCase(process.getName(), processName)).count();
                        return count > 0;
                    };
        }

        return DEFAULT_PREDICATE;
    }

    protected static class ReplacementResult {
        private final List<eu.domibus.common.model.configuration.Party> removedParties = new ArrayList<>();

        private final Configuration updatedConfiguration;

        public ReplacementResult(Configuration updatedConfiguration, List<eu.domibus.common.model.configuration.Party> removedParties) {
            this.updatedConfiguration = updatedConfiguration;
            this.removedParties.addAll(removedParties);
        }

        public ReplacementResult(Configuration updatedConfiguration) {
            this.updatedConfiguration = updatedConfiguration;
        }

        public Configuration getUpdatedConfiguration() {
            return updatedConfiguration;
        }

        public List<eu.domibus.common.model.configuration.Party> getRemovedParties() {
            return Collections.unmodifiableList(removedParties);
        }

        public void addRemovedParty(eu.domibus.common.model.configuration.Party party) {
            this.removedParties.add(party);
        }

        public void addRemovedParties(eu.domibus.common.model.configuration.Party... parties) {
            addRemovedParties(Arrays.asList(parties));
        }

        public void addRemovedParties(List<eu.domibus.common.model.configuration.Party> parties) {
            this.removedParties.addAll(parties);
        }

        public void clearRemovedParties() {
            this.removedParties.clear();
        }
    }

    protected ReplacementResult replaceParties(List<Party> partyList, Configuration configuration) {

        List<eu.domibus.common.model.configuration.Party> newParties = partyConverter.partyListToConfigurationPartyList(partyList);

        List<eu.domibus.common.model.configuration.Party> removedParties = updateConfigurationParties(newParties, configuration);

        updatePartyIdTypes(newParties, configuration);

        updateProcessConfiguration(partyList, configuration);

        return new ReplacementResult(configuration, removedParties);
    }

    private List<eu.domibus.common.model.configuration.Party> updateConfigurationParties(List<eu.domibus.common.model.configuration.Party> newParties, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        Parties parties = businessProcesses.getPartiesXml();

        List<eu.domibus.common.model.configuration.Party> removedParties = parties.getParty().stream()
                .filter(existingP -> newParties.stream().noneMatch(newP -> newP.getName().equals(existingP.getName())))
                .collect(toList());
        preventGatewayPartyRemoval(removedParties);

        parties.getParty().clear();
        parties.getParty().addAll(newParties);
        return removedParties;
    }

    private void preventGatewayPartyRemoval(List<eu.domibus.common.model.configuration.Party> removedParties) {
        eu.domibus.common.model.configuration.Party partyMe = pModeProvider.getGatewayParty();
        if (partyMe == null) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Cannot find the party describing the current system. ");
        }
        if (removedParties.stream().anyMatch(party -> party.getName().equals(partyMe.getName()))) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, EXCEPTION_CANNOT_DELETE_PARTY_CURRENT_SYSTEM);
        }
    }

    protected void updatePartyIdTypes(List<eu.domibus.common.model.configuration.Party> newParties, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        Parties parties = businessProcesses.getPartiesXml();
        PartyIdTypes partyIdTypes = parties.getPartyIdTypes();
        List<PartyIdType> partyIdType = partyIdTypes.getPartyIdType();

        newParties.forEach(party -> {
            party.getIdentifiers().forEach(identifier -> {
                if (!partyIdType.contains(identifier.getPartyIdType())) {
                    partyIdType.add(identifier.getPartyIdType());
                }
            });
        });
    }

    private void updateProcessConfiguration(List<Party> partyList, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        List<Process> processes = businessProcesses.getProcesses();

        processes.forEach(process -> {
            updateProcessConfigurationInitiatorParties(partyList, process);
            updateProcessConfigurationResponderParties(partyList, process);
        });
    }

    private void updateProcessConfigurationResponderParties(List<Party> partyList, Process process) {
        Set<String> rParties = partyList.stream()
                .filter(p -> p.getProcessesWithPartyAsResponder().stream()
                        .anyMatch(pp -> process.getName().equalsIgnoreCase(pp.getName())))
                .map(p -> p.getName())
                .collect(Collectors.toSet());

        if (process.getResponderPartiesXml() == null) {
            process.setResponderPartiesXml(new ResponderParties());
        }
        List<ResponderParty> rp = process.getResponderPartiesXml().getResponderParty();
        rp.removeIf(x -> !rParties.contains(x.getName()));
        rp.addAll(rParties.stream().filter(name -> rp.stream().noneMatch(x -> name.equalsIgnoreCase(x.getName())))
                .map(name -> {
                    ResponderParty y = new ResponderParty();
                    y.setName(name);
                    return y;
                }).collect(Collectors.toSet()));
        if (rp.isEmpty()) {
            process.setResponderPartiesXml(null);
        }
    }

    private void updateProcessConfigurationInitiatorParties(List<Party> partyList, Process process) {
        Set<String> iParties = partyList.stream()
                .filter(p -> p.getProcessesWithPartyAsInitiator().stream()
                        .anyMatch(pp -> process.getName().equalsIgnoreCase(pp.getName())))
                .map(p -> p.getName())
                .collect(Collectors.toSet());

        if (process.getInitiatorPartiesXml() == null) {
            process.setInitiatorPartiesXml(new InitiatorParties());
        }
        List<InitiatorParty> ip = process.getInitiatorPartiesXml().getInitiatorParty();
        ip.removeIf(x -> !iParties.contains(x.getName()));
        ip.addAll(iParties.stream().filter(name -> ip.stream().noneMatch(x -> name != null && name.equalsIgnoreCase(x.getName())))
                .map(name -> {
                    InitiatorParty y = new InitiatorParty();
                    y.setName(name);
                    return y;
                }).collect(Collectors.toSet()));
        if (ip.isEmpty()) {
            process.setInitiatorPartiesXml(null);
        }
    }

    /**
     * Saves the Admin Console party list as an exclusive PMode update, under the current domain's PMode lock shared
     * with dynamic-party registration; see {@link SynchronizedTransactionService} for the order of connection, lock and
     * transaction completion. The Admin Console calls without an enclosing transaction, so the transaction completes
     * before the lock is released. On failure, the loaded PMode and derived process caches
     * are invalidated under the same lock. An enclosing caller transaction would retain control of its completion;
     * this local lock does not serialize other nodes. Truststore file writes remain outside database rollback.
     * <p>
     * For a call without an enclosing transaction (the Admin Console path), the certificate table is synchronized
     * from the truststore after the lock and transaction have completed. Its separate transaction needs another
     * connection. A failure of this last step is propagated although the PMode and truststore changes are already
     * persisted; synchronization can be repeated and is also run by the scheduled certificate job.
     * <p>
     * An enclosing transaction is different: returning from execute does not complete it or release a monitor held
     * by the caller. The certificate synchronization below still requests a second connection under that monitor.
     * This remaining pool-exhaustion risk is covered by PModeLockOrderingIT's nested-save case. Moving this phase
     * after the caller's completion requires explicit orchestration by that caller; afterCompletion alone does not
     * guarantee that the caller has released its monitor. Do not change REQUIRED/REQUIRES_NEW to hide this case.
     *
     * @param partyList retained parties; dynamic parties are removed from this list before updating the PMode XML
     * @param partyToCertificateMap uploaded certificates indexed by party name
     * @return validation issues reported while saving the PMode
     * @throws PModeValidationException if an existing certificate cannot be verified for dynamic-party removal
     */
    @Override
    public List<ValidationIssue> updateParties(List<Party> partyList, Map<String, String> partyToCertificateMap) throws PModeValidationException {
        // exclusive PMode update: the loaded PMode is invalidated under the lock if the save or its commit fails
        final List<ValidationIssue> result = synchronizedTransactionService.execute(
                ConfigurationLockContainer.getForDomain(domainProvider.getCurrentDomain()),
                () -> doUpdateParties(partyList, partyToCertificateMap), pModeProvider::invalidateConfiguration);
        synchronizeCertificateTable();
        return result;
    }

    /**
     * Validates and persists Parties Save inside the caller's transaction and PMode lock. Discovery SIGN evidence
     * is captured while the dynamic rows still exist. Certificate uploads precede dynamic-certificate cleanup
     * because a later upload failure cannot restore certificates already removed from the file-backed truststore.
     */
    private List<ValidationIssue> doUpdateParties(List<Party> partyList, Map<String, String> partyToCertificateMap) {
        sanitizeParties(partyList);

        validatePartyCertificates(partyToCertificateMap);

        // Capture certificate references before deleting the dynamic rows; raw PMode XML omits them.
        final List<String> dynamicPartyNamesToRemove = findDynamicPartyNamesToRemove(partyList);
        final Map<String, String> certificateFingerprintsByAlias =
                dynamicDiscoveryCertificateCleanupService.getCertificateFingerprintsForDynamicPartyRemoval(dynamicPartyNamesToRemove);
        dynamicPartyNamesToRemove.forEach(dynamicPartyDao::deleteByName);

        Configuration configuration = getCurrentConfiguration();

        //exclude dynamic parties because they are not in the raw pMode
        partyList.removeIf(Party::isDynamic);
        ReplacementResult replacementResult = replaceParties(partyList, configuration);

        List<ValidationIssue> result = updateConfiguration(new Date(), replacementResult.getUpdatedConfiguration());

        updatePartyCertificate(partyToCertificateMap, replacementResult, certificateFingerprintsByAlias);

        dynamicDiscoveryLookupService.deleteDdcLookupsByPartyNames(dynamicPartyNamesToRemove);

        return result;
    }

    /**
     * Finds persisted dynamic parties omitted from the submitted Admin Console list in the current transaction.
     * The shared PMode cache may contain another save's uncommitted changes, so it cannot determine which rows
     * this save must remove. Raw PMode XML also omits these separately persisted parties.
     *
     * @param partyList parties retained by the user
     * @return internal names of dynamic parties selected for removal, not PartyId values or certificate aliases
     */
    private List<String> findDynamicPartyNamesToRemove(List<Party> partyList) {
        final Set<String> retainedDynamicPartyNames = partyList.stream()
                .filter(Party::isDynamic)
                .map(Party::getName)
                .collect(toSet());
        return dynamicPartyDao.findDynamicPartyNames().stream()
                .filter(partyName -> !retainedDynamicPartyNames.contains(partyName))
                .collect(toList());
    }

    protected void validatePartyCertificates(Map<String, String> partyToCertificateMap) {
        int maxSize = domibusPropertyProvider.getIntegerProperty(DOMIBUS_FILE_UPLOAD_MAX_SIZE);

        List<Map.Entry<String, String>> wrongCertificates = partyToCertificateMap.entrySet().stream()
                .filter(entry -> entry.getValue().length() > maxSize)
                .collect(toList());
        if (wrongCertificates.size() == 0) {
            LOG.trace("All certificates pass max length validation");
            return;
        }

        List<ValidationIssue> errors = wrongCertificates.stream()
                .map(entry -> new ValidationIssue(
                                entry.getKey() + " party certificate: " + "The size " + entry.getValue().length() + " exceeds the maximum size limit of " + maxSize,
                                ValidationIssue.Level.ERROR
                        )
                )
                .collect(Collectors.toList());
        throw new PModeValidationException("Error validating party certificates.", errors);
    }

    protected List<ValidationIssue> updateConfiguration(Date configurationDate, Configuration updatedConfiguration) throws PModeValidationException {
        ZonedDateTime confDate = ZonedDateTime.ofInstant(configurationDate.toInstant(), ZoneOffset.UTC);
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ssO");
        String updatedDescription = "Updated parties to version of " + confDate.format(formatter);

        try {
            byte[] updatedPMode = pModeProvider.serializePModeConfiguration(updatedConfiguration);
            List<ValidationIssue> result = pModeProvider.updatePModes(updatedPMode, updatedDescription);
            return result;
        } catch (XmlProcessingException e) {
            LOG.error("Error writing current PMode", e);
            throw pModeValidationHelper.getPModeValidationException(e, "Error writing current PMode due to: ");
        }
    }

    /**
     * Updates certificates for the saved party list: remove obsolete static-party aliases, apply uploads, remove
     * eligible dynamic-party aliases. Uploads run before dynamic cleanup so
     * an upload failure cannot remove a dynamic party's certificates before database rollback restores that party.
     * Earlier completed truststore writes are not undone if a later operation fails.
     *
     * @param partyToCertificateMap uploaded certificates indexed by party name
     * @param replacementResult updated PMode and static parties removed from it
     * @param certificateFingerprintsByAlias discovery certificates captured before removing dynamic parties
     */
    protected void updatePartyCertificate(Map<String, String> partyToCertificateMap, ReplacementResult replacementResult,
                                          Map<String, String> certificateFingerprintsByAlias) {

        List<String> aliases = getRemovedParties(replacementResult);
        removePartyCertificate(aliases);

        addPartyCertificate(partyToCertificateMap);

        dynamicDiscoveryCertificateCleanupService.deleteCertificatesForRemovedDynamicParties(certificateFingerprintsByAlias);
    }

    /**
     * Synchronizes the certificate table with the truststore and keystore of the current domain. It runs in its own
     * transaction and must be called without holding the domain's PMode lock.
     */
    private void synchronizeCertificateTable() {
        Domain currentDomain = domainProvider.getCurrentDomain();
        final KeyStore trustStore = multiDomainCertificateProvider.getTrustStore(currentDomain);
        final KeyStore keyStore = multiDomainCertificateProvider.getKeyStore(currentDomain);
        certificateService.saveCertificateAndLogRevocation(trustStore, keyStore, () -> false);
    }

    /**
     * Add new certificates to parties
     *
     * @param partyToCertificateMap pair of partyName and certificate content
     */
    protected void addPartyCertificate(Map<String, String> partyToCertificateMap) {
        Domain currentDomain = domainProvider.getCurrentDomain();

        List<CertificateEntry> certificates = new ArrayList<>();
        for (Map.Entry<String, String> pair : partyToCertificateMap.entrySet()) {
            if (pair.getValue() == null) {
                continue;
            }

            String partyName = pair.getKey();
            String certificateContent = pair.getValue();
            try {
                X509Certificate cert = certificateService.loadCertificate(certificateContent);
                certificates.add(new CertificateEntry(partyName, cert));
            } catch (DomibusCertificateException e) {
                LOG.error("Error deserializing certificate", e);
                throw new IllegalStateException(e);
            }
        }
        if (CollectionUtils.isNotEmpty(certificates)) {
            multiDomainCertificateProvider.addCertificatesToTrustStore(currentDomain, certificates, true);
        }
    }

    protected void removePartyCertificate(final List<String> aliases) {
        if (CollectionUtils.isNotEmpty(aliases)) {
            Domain currentDomain = domainProvider.getCurrentDomain();
            multiDomainCertificateProvider.removeCertificatesFromTrustStore(currentDomain, aliases);
        }
    }

    protected List<String> getRemovedParties(ReplacementResult replacementResult) {
        return replacementResult.getRemovedParties().stream().map(party -> party.getName()).collect(toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<eu.domibus.api.process.Process> getAllProcesses() {
        //Retrieve all processes, needed in UI console to be able to check
        List<eu.domibus.common.model.configuration.Process> allProcesses;
        try {
            allProcesses = pModeProvider.findAllProcesses();
        } catch (IllegalStateException e) {
            return new ArrayList<>();
        }
        List<eu.domibus.api.process.Process> processes = partyConverter.processListToProcessAPIList(allProcesses);
        return processes;
    }

    /**
     * {@inheritDoc}
     *
     * @param party              Party object
     * @param certificateContent certificate content in base64
     */
    @Override
    public void createParty(final Party party, final String certificateContent) throws PModeException {
        //read PMode configuration
        Configuration configuration = getCurrentConfiguration();

        //check if party exists
        final String partyName = party.getName();
        boolean partyExists = configuration.getBusinessProcesses().getPartiesXml().getParty().stream()
                .anyMatch(p -> StringUtils.equalsIgnoreCase(p.getName(), partyName));
        if (partyExists) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Party with partyName=[" + partyName + "] already exists!");
        }

        eu.domibus.common.model.configuration.Party configParty = partyConverter.partyToConfigurationParty(party);
        List<eu.domibus.common.model.configuration.Party> configParties = Collections.singletonList(configParty);

        doAddParty(party, certificateContent, configuration, configParty, configParties);
    }

    private void doAddParty(Party party, String certificateContent, Configuration configuration, eu.domibus.common.model.configuration.Party configParty, List<eu.domibus.common.model.configuration.Party> configParties) {
        //add new party to configuration
        addPartyToConfiguration(configParty, configuration);

        //update party id types
        updatePartyIdTypes(configParties, configuration);

        //update processes
        addProcessConfiguration(party, configuration);

        //update the PMode configuration
        updateConfiguration(new Date(System.currentTimeMillis()), configuration);

        //add certificate as well
        if (StringUtils.isNotBlank(certificateContent)) {
            Map<String, String> map = new HashMap<>();
            map.put(party.getName(), certificateContent);
            addPartyCertificate(map);
        }
    }

    @Override
    public void removeDynamicPartiesOlderThan(Date dateLimit) {
        final String accessPointPartyName = pModeProvider.getGatewayParty().getName();
        final Set<String> partiesWithActiveLookups = new HashSet<>(dynamicDiscoveryLookupDao.findPartyNamesWithActiveLookups(dateLimit));
        final List<String> partyNames = new ArrayList<>();
        for (eu.domibus.common.model.configuration.Party party : pModeProvider.findAllParties()) {
            // The local access point must never be removed, even if it is marked dynamic.
            if (StringUtils.equalsIgnoreCase(party.getName(), accessPointPartyName)) {
                LOG.info("Keeping party [{}] during expiry cleanup because it is the access point party", party.getName());
                continue;
            }
            if (!isDynamicPartyOlderThan(party, dateLimit)) {
                LOG.debug("Skipping party [{}] during expiry cleanup: it is static or its last update is not older than [{}]", party.getName(), dateLimit);
                continue;
            }
            if (partiesWithActiveLookups.contains(party.getName())) {
                LOG.debug("Keeping dynamic party [{}]: a discovery lookup is still active despite the older party timestamp", party.getName());
                continue;
            }
            partyNames.add(party.getName());
        }

        if (CollectionUtils.isEmpty(partyNames)) {
            LOG.debug("No dynamic parties older than [{}] found", dateLimit);
            return;
        }

        LOG.debug("Removing [{}] dynamic parties [{}] that are older than [{}]", partyNames.size(), partyNames, dateLimit);
        pModeProvider.removePartiesAndPersist(partyNames);
    }

    /**
     * Extracted from the expiry predicate to separate party-age eligibility from lookup protection.
     * Uses modification time, then creation time; a dynamic party with neither is an expiry candidate.
     * Static parties never qualify. The caller must still retain candidates with active/undated lookups.
     */
    private boolean isDynamicPartyOlderThan(eu.domibus.common.model.configuration.Party party, Date dateLimit) {
        if (!party.isDynamic()) {
            LOG.debug("Keeping static party [{}] during dynamic-party expiry", party.getName());
            return false;
        }
        final Date lastUpdate = party.getModificationTime() != null ? party.getModificationTime() : party.getCreationTime();
        if (lastUpdate == null) {
            LOG.warn("Invalid dynamic party [{}] has no creation or modification time; checking discovery references before removal", party.getName());
            return true;
        }
        if (!lastUpdate.before(dateLimit)) {
            LOG.debug("Keeping dynamic party [{}]: last update [{}] is not older than [{}]", party.getName(), lastUpdate, dateLimit);
            return false;
        }
        return true;
    }

    /**
     * Add a {@code Party} to configuration
     *
     * @param configParty
     * @param configuration
     */
    protected void addPartyToConfiguration(eu.domibus.common.model.configuration.Party configParty, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        Parties parties = businessProcesses.getPartiesXml();

        parties.getParty().add(configParty);
    }

    /**
     * Make the links between current Party and Processes (Initator and Responder)
     *
     * @param party
     * @param configuration
     */
    protected void addProcessConfiguration(Party party, Configuration configuration) {
        if (party.getProcessesWithPartyAsInitiator() != null) {
            party.getProcessesWithPartyAsInitiator().forEach(process -> addProcessConfigurationInitiatorParties(party, process, configuration));
        }
        if (party.getProcessesWithPartyAsResponder() != null) {
            party.getProcessesWithPartyAsResponder().forEach(process -> addProcessConfigurationResponderParties(party, process, configuration));
        }
    }

    /**
     * @param party
     * @param process
     * @param configuration
     */
    protected void addProcessConfigurationInitiatorParties(Party party, eu.domibus.api.process.Process process, Configuration configuration) {
        Process configProcess = getProcess(process.getName(), configuration);
        if (configProcess != null) {
            if (configProcess.getInitiatorPartiesXml() == null) {
                configProcess.setInitiatorPartiesXml(new InitiatorParties());
            }
            List<InitiatorParty> initiatorPartyList = configProcess.getInitiatorPartiesXml().getInitiatorParty();
            InitiatorParty initiatorParty = new InitiatorParty();
            initiatorParty.setName(party.getName());
            initiatorPartyList.add(initiatorParty);
        }
    }

    /**
     * @param party
     * @param process
     * @param configuration
     */
    protected void addProcessConfigurationResponderParties(Party party, eu.domibus.api.process.Process process, Configuration configuration) {
        Process configProcess = getProcess(process.getName(), configuration);
        if (configProcess != null) {
            if (configProcess.getResponderPartiesXml() == null) {
                configProcess.setResponderPartiesXml(new ResponderParties());
            }
            List<ResponderParty> responderPartyList = configProcess.getResponderPartiesXml().getResponderParty();
            ResponderParty responderParty = new ResponderParty();
            responderParty.setName(party.getName());
            responderPartyList.add(responderParty);
        }
    }

    /**
     * Returns the process identified by processName
     * If not found throws an Exception
     *
     * @param processName
     * @param configuration
     * @return
     */
    protected Process getProcess(final String processName, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        Process configProcess = businessProcesses.getProcesses().stream().filter(p -> p.getName().equalsIgnoreCase(processName)).findFirst().orElse(null);
        if (configProcess == null) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Process name [" + processName + "] not found in PModeConfiguration");
        }
        return configProcess;
    }

    /**
     * {@inheritDoc}
     *
     * @param partyName
     */
    @Override
    public void deleteParty(String partyName) throws PModeException {
        if (pModeProvider.isDynamicParty(partyName)) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Dynamic party [" + partyName
                    + "] cannot be deleted through the party API. Use Parties -> Save in the Admin Console.");
        }
        Configuration configuration = getCurrentConfiguration();

        doRemoveParty(configuration, partyName);

        //update PMode configuration
        updateConfiguration(new Date(System.currentTimeMillis()), configuration);
    }

    private void doRemoveParty(Configuration configuration, String partyName) {
        //check if party is not in use
        checkPartyInUse(partyName);

        initConfigurationParties(configuration);

        //get all parties
        List<eu.domibus.common.model.configuration.Party> allParties = configuration.getBusinessProcesses().getPartiesXml().getParty();

        //find the party to be deleted
        eu.domibus.common.model.configuration.Party partyToBeDeleted = getParty(partyName, allParties);

        //remove party from configuration
        removePartyFromConfiguration(partyToBeDeleted, configuration);

        //remove party id types
        removePartyIdTypes(partyToBeDeleted, configuration);

        //update processes
        removeProcessConfiguration(partyToBeDeleted, configuration);

        //remove certificate
        removePartyCertificate(Collections.singletonList(partyToBeDeleted.getName()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> findPushToPartyNamesForTest() {
        String selfParty = getGatewayPartyIdentifier();
        List<MessageExchangePattern> meps = getPushMeps();
        return pModeProvider.findPartiesByInitiatorServiceAndAction(selfParty, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, meps);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> findPullToPartyNamesForTest() {
        String selfParty = getGatewayPartyIdentifier();
        List<MessageExchangePattern> meps = getPullMeps();
        return pModeProvider.findPartiesByResponderServiceAndAction(selfParty, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, meps);
    }

    @Override
    @Transactional
    public List<String> findPushFromPartyNamesForTest() {
        String selfParty = getGatewayPartyIdentifier();
        List<MessageExchangePattern> meps = getPushMeps();
        return pModeProvider.findPartiesByResponderServiceAndAction(selfParty, Ebms3Constants.TEST_SERVICE, Ebms3Constants.TEST_ACTION, meps);
    }

    /**
     * Search for a Party among the list
     *
     * @param partyName
     * @param allParties
     * @return
     */
    protected eu.domibus.common.model.configuration.Party getParty(String partyName, List<eu.domibus.common.model.configuration.Party> allParties) {
        eu.domibus.common.model.configuration.Party partyToSearch =
                allParties.stream().filter(party -> party.getName().equalsIgnoreCase(partyName)).findFirst().orElse(null);
        if (partyToSearch == null) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Party with partyName=[" + partyName + "] not found!");
        }
        return partyToSearch;
    }

    protected void removePartyFromConfiguration(eu.domibus.common.model.configuration.Party partyToBeDeleted, Configuration configuration) throws PModeException {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        Parties parties = businessProcesses.getPartiesXml();
        if (!parties.getParty().remove(partyToBeDeleted)) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, "Party having name [" + partyToBeDeleted.getName() + "] not deleted from PMode");
        }
    }

    protected void removePartyIdTypes(eu.domibus.common.model.configuration.Party partyToBeDeleted,
                                      Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        List<PartyIdType> partyIdTypeList = businessProcesses.getPartiesXml().getPartyIdTypes().getPartyIdType();

        Set<PartyIdType> toBeDeleted = partyToBeDeleted.getIdentifiers().stream().map(Identifier::getPartyIdType).collect(Collectors.toSet());
        Set<PartyIdType> existing = businessProcesses.getPartiesXml().getParty().stream().
                flatMap(party -> party.getIdentifiers().stream().map(Identifier::getPartyIdType)).collect(Collectors.toSet());

        Map<Boolean, List<PartyIdType>> filtered = toBeDeleted.stream()
                .collect(partitioningBy(existing::contains));

        List<PartyIdType> difference = filtered.get(false);

        //remove those partyIdType not used anymore
        if (!difference.isEmpty()) {
            partyIdTypeList.removeAll(difference);
        }
    }

    protected void removeProcessConfiguration(eu.domibus.common.model.configuration.Party configParty, Configuration configuration) {
        BusinessProcesses businessProcesses = configuration.getBusinessProcesses();
        List<Process> processes = businessProcesses.getProcesses();
        Party party = partyConverter.configurationPartyToParty(configParty);

        processes.forEach(process -> removeProcessConfigurationInitiatorResponderParties(party, process));
    }

    protected void removeProcessConfigurationInitiatorResponderParties(Party party, Process process) {

        if (process.getInitiatorPartiesXml() == null) {
            process.setInitiatorPartiesXml(new InitiatorParties());
        }
        List<InitiatorParty> initiatorPartyList = process.getInitiatorPartiesXml().getInitiatorParty();
        initiatorPartyList.removeIf(x -> x.getName().equalsIgnoreCase(party.getName()));

        if (process.getResponderPartiesXml() == null) {
            process.setResponderPartiesXml(new ResponderParties());
        }
        List<ResponderParty> responderPartyList = process.getResponderPartiesXml().getResponderParty();
        responderPartyList.removeIf(x -> x.getName().equalsIgnoreCase(party.getName()));
    }

    @Override
    public void updateParty(Party party, String certificateContent) throws PModeException {
        sanitizeParty(party);

        final String partyName = party.getName();
        Configuration configuration = getCurrentConfiguration();

        doRemoveParty(configuration, partyName);

        eu.domibus.common.model.configuration.Party newParty = partyConverter.partyToConfigurationParty(party);
        List<eu.domibus.common.model.configuration.Party> allParties = configuration.getBusinessProcesses().getPartiesXml().getParty();
        doAddParty(party, certificateContent, configuration, newParty, allParties);
    }

    /**
     * Checks if a Party is in use
     *
     * @param partyName
     */
    protected void checkPartyInUse(String partyName) throws PModeException {
        //check if party is not in use
        String partyMe = pModeProvider.getGatewayParty().getName();
        if (partyMe.equalsIgnoreCase(partyName)) {
            throw new PModeException(DomibusCoreErrorCode.DOM_003, EXCEPTION_CANNOT_DELETE_PARTY_CURRENT_SYSTEM);
        }
    }

    /**
     * Read latest configuration from PMode
     *
     * @return Configuration object
     */
    protected Configuration getCurrentConfiguration() throws PModeException {
        return pModeProvider.getCurrentConfiguration();
    }

    /**
     * It will populate PartyIdTypes from {@code Configuration} and call init for each {@code Party}
     *
     * @param configuration Configuration object
     */
    protected void initConfigurationParties(Configuration configuration) {
        configuration.getBusinessProcesses().setPartyIdTypes(new HashSet<>(configuration.getBusinessProcesses().getPartiesXml().getPartyIdTypes().getPartyIdType()));
        for (final eu.domibus.common.model.configuration.Party party : configuration.getBusinessProcesses().getPartiesXml().getParty()) {
            party.init(configuration);
        }
    }

    protected void sanitizeParties(List<Party> parties) {
        parties.forEach(this::sanitizeParty);
    }

    protected void sanitizeParty(Party party) {
        party.setName(StringUtils.trim(party.getName()));
        party.getIdentifiers().forEach(id -> {
            id.setPartyId(StringUtils.trim(id.getPartyId()));
            eu.domibus.api.party.PartyIdType partyIdType = id.getPartyIdType();
            if (partyIdType != null) {
                partyIdType.setName(StringUtils.trim(partyIdType.getName()));
            }
        });
    }
}
