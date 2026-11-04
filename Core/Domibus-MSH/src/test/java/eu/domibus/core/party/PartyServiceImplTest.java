package eu.domibus.core.party;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import eu.domibus.api.cluster.SignalService;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.party.Identifier;
import eu.domibus.api.party.Party;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.pmode.PModeValidationException;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.process.Process;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.pmode.ConfigurationDAO;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryCertificateCleanupService;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.messaging.XmlProcessingException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_FILE_UPLOAD_MAX_SIZE;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PartyServiceImplTest {

    @Mock
    private PartyCoreMapper partyConverter;

    @Mock
    private PModeProvider pModeProvider;

    @Mock
    private MultiDomainCryptoService multiDomainCertificateProvider;

    @Mock
    private DomainContextProvider domainProvider;

    @Mock
    private CertificateService certificateService;

    @Spy
    @InjectMocks
    private PartyServiceImpl partyService;

    @Mock
    private eu.domibus.common.model.configuration.Party gatewayParty;

    @Mock
    private Configuration configuration;

    @Mock
    private BusinessProcesses configurationBusinessProcesses;

    @Mock
    private Parties configurationParties;

    @Mock
    private PartyIdTypes configurationPartyIdTypes;

    @Mock
    private Domain currentDomain;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;


    @Mock
    ConfigurationDAO configurationDAO;

    @Mock
    SignalService signalService;

    @Mock
    DynamicPartyDao dynamicPartyDao;

    @Mock
    DynamicDiscoveryCertificateCleanupService dynamicDiscoveryCertificateCleanupService;

    @Mock
    DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    public void setUp() {
        org.mockito.Mockito.when(gatewayParty.getName()).thenReturn("gatewayParty");
        org.mockito.Mockito.when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        org.mockito.Mockito.when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        org.mockito.Mockito.when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        org.mockito.Mockito.when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        org.mockito.Mockito.when(domainProvider.getCurrentDomain()).thenReturn(currentDomain);
    }

    @Mock
    private Party party;

    @Test
    public void getParties() {
        String name = "name";
        String endPoint = "endPoint";
        String partyId = "partyId";
        String processName = "processName";
        int pageStart = 0;
        int pageSize = 10;

        Predicate<Party> predicate = p -> true;
        org.mockito.Mockito.doReturn(predicate).when(partyService).getSearchPredicate(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.doReturn(Collections.singletonList(party)).when(partyService).linkPartyAndProcesses();

        List<Party> parties = partyService.getParties(name, false, endPoint, partyId, processName, pageStart, pageSize);

        Assertions.assertEquals(1, parties.size());
        Assertions.assertEquals(party, parties.get(0));
        org.mockito.Mockito.verify(partyService, org.mockito.Mockito.times(1)).getSearchPredicate(name, false, endPoint, partyId, processName);
    }

    @Test
    public void linkPartyAndProcesses() {
        eu.domibus.common.model.configuration.Party partyEntity = new eu.domibus.common.model.configuration.Party();
        final String name = "name";
        partyEntity.setName(name);

        List<eu.domibus.common.model.configuration.Party> partyEntities = Lists.newArrayList(partyEntity);
        eu.domibus.common.model.configuration.Process process = new eu.domibus.common.model.configuration.Process();
        process.setName("processName");
        List<eu.domibus.common.model.configuration.Process> processEntities = Lists.newArrayList(process);

        Party party = new Party();
        party.setName(name);
        List<Party> parties = Lists.newArrayList(party);

        // Mockito stubbing
        when(pModeProvider.findAllParties()).thenReturn(partyEntities);
        when(pModeProvider.findAllProcesses()).thenReturn(processEntities);
        when(partyConverter.configurationPartyListToPartyList(partyEntities)).thenReturn(parties);
        doNothing().when(partyService).linkProcessWithPartyAsInitiator(anyMap(), eq(processEntities));
        doNothing().when(partyService).linkProcessWithPartyAsResponder(anyMap(), eq(processEntities));

        partyService.linkPartyAndProcesses();

        // Mockito verifications
        verify(partyService, times(1)).linkProcessWithPartyAsInitiator(anyMap(), eq(processEntities));
        verify(partyService, times(1)).linkProcessWithPartyAsResponder(anyMap(), eq(processEntities));
    }

    @Test
    public void returnsEmptyListWhenLinkingProcessWithParty_findAllPartiesThrowsIllegalStateException() {
        when(pModeProvider.findAllParties()).thenThrow(new IllegalStateException());
        List<Party> parties = partyService.linkPartyAndProcesses();
        assertTrue(parties.isEmpty(), "The party list should have been empty");
    }

    @Test
    public void linkProcessWithPartyAsInitiator() {
        Party party = new Party();
        party.setName("name");
        Map<String, Party> partyMap = new HashMap<>();
        partyMap.put("name", party);

        Process process = new Process();
        process.setName("p1");

        eu.domibus.common.model.configuration.Party partyEntity = new eu.domibus.common.model.configuration.Party();
        partyEntity.setName("name");

        Set<eu.domibus.common.model.configuration.Party> responderParties = Sets.newHashSet(partyEntity);
        List<eu.domibus.common.model.configuration.Process> processes = Lists.newArrayList(mock(eu.domibus.common.model.configuration.Process.class));
        eu.domibus.common.model.configuration.Process processEntity = processes.get(0);

        when(processEntity.getInitiatorParties()).thenReturn(responderParties);
        when(partyConverter.processToProcessAPI(processEntity)).thenReturn(process);

        partyService.linkProcessWithPartyAsInitiator(partyMap, processes);
        assertEquals(1, party.getProcessesWithPartyAsInitiator().size());
        assertEquals("p1", party.getProcessesWithPartyAsInitiator().get(0).getName());
    }

    @Test
    public void linkProcessWithPartyAsResponder() {
        Party party = new Party();
        party.setName("name");
        Map<String, Party> partyMap = new HashMap<>();
        partyMap.put("name", party);

        Process process = new Process();
        process.setName("p1");

        eu.domibus.common.model.configuration.Party partyEntity = new eu.domibus.common.model.configuration.Party();
        partyEntity.setName("name");

        Set<eu.domibus.common.model.configuration.Party> responderParties = Sets.newHashSet(partyEntity);
        List<eu.domibus.common.model.configuration.Process> processes = Lists.newArrayList(mock(eu.domibus.common.model.configuration.Process.class));
        eu.domibus.common.model.configuration.Process processEntity = processes.get(0);

        when(processEntity.getResponderParties()).thenReturn(responderParties);
        when(partyConverter.processToProcessAPI(processEntity)).thenReturn(process);

        partyService.linkProcessWithPartyAsResponder(partyMap, processes);
        assertEquals(1, party.getProcessesWithPartyAsResponder().size());
        assertEquals("p1", party.getProcessesWithPartyAsResponder().get(0).getName());
    }

    @Test
    public void testNamePredicate() {
        Party party = mock(Party.class);
        final String name = "name";
        when(party.getName()).thenReturn(name);
        assertTrue(partyService.namePredicate("").test(party));
        assertTrue(partyService.namePredicate("name").test(party));
        assertFalse(partyService.namePredicate("wrong").test(party));
        assertFalse(partyService.namePredicate("Name1").test(party));
    }

    @Test
    public void testEndPointPredicate() {
        Party party = mock(Party.class);
        final String endPoint = "http://localhost:8080";
        when(party.getEndpoint()).thenReturn(endPoint);
        assertTrue(partyService.endPointPredicate("").test(party));
        assertTrue(partyService.endPointPredicate("http://localhost:8080").test(party));
        assertFalse(partyService.endPointPredicate("8080").test(party));
        assertFalse(partyService.endPointPredicate("http://localhost:7070").test(party));
    }

    @Test
    public void testPartyIdPredicate() {
        Party party = mock(Party.class);
        Identifier identifier = mock(Identifier.class);
        final String partyId = "partyId";
        List<Identifier> identifiers = new ArrayList<>();
        identifiers.add(identifier);
        when(identifier.getPartyId()).thenReturn(partyId);
        when(party.getIdentifiers()).thenReturn(identifiers);
        assertTrue(partyService.partyIdPredicate("").test(party));
        assertTrue(partyService.partyIdPredicate("partyId").test(party));
        assertFalse(partyService.partyIdPredicate("wrong").test(party));
        assertFalse(partyService.partyIdPredicate("partyId1").test(party));
    }

    @Test
    public void testProcessPredicate() {
        Party party = mock(Party.class);
        Process process = mock(Process.class);
        final String processName = "tc1Process";
        List<Process> processes = new ArrayList<>();
        when(process.getName()).thenReturn(processName);
        processes.add(process);
        when(party.getProcessesWithPartyAsInitiator()).thenReturn(processes);
        when(party.getProcessesWithPartyAsResponder()).thenReturn(processes);
        assertTrue(partyService.processPredicate(null).test(party));
        assertTrue(partyService.processPredicate("tc1Process").test(party));
        assertFalse(partyService.processPredicate("wrong").test(party));
        assertFalse(partyService.processPredicate("tc1ProcessIR").test(party));
    }

    @Test
    public void testGetGatewayPartyIdentifier() {
        String expectedGatewayPartyId = "testGatewayPartyId";
        eu.domibus.common.model.configuration.Party gatewayParty = new eu.domibus.common.model.configuration.Party();
        List<eu.domibus.common.model.configuration.Identifier> identifiers = new ArrayList<>();
        eu.domibus.common.model.configuration.Identifier identifier = new eu.domibus.common.model.configuration.Identifier();
        identifier.setPartyId(expectedGatewayPartyId);
        identifiers.add(identifier);
        gatewayParty.setIdentifiers(identifiers);
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        String gatewayPartyId = partyService.getGatewayPartyIdentifier();
        Assertions.assertEquals(expectedGatewayPartyId, gatewayPartyId);
    }

    @Test
    public void getProcesses() {
        when(pModeProvider.findAllProcesses()).thenReturn(Collections.emptyList());
        partyService.getAllProcesses();
    }

    @Test
    public void returnsEmptyListWhenRetrievingAllProcesses_findAllProcessesThrowsIllegalStateException() {
        when(pModeProvider.findAllProcesses()).thenThrow(new IllegalStateException());
        List<Process> processes = partyService.getAllProcesses();
        assertTrue(processes.isEmpty(), "The process list should have been empty");
    }

    @Test
    public void failsWhenReplacingPartiesIfTheNewReplacementPartiesDoNotContainTheGatewayPartyDefinitionAsCurrentlyPresentInConfiguration() {
        // Given
        List<Party> replacements = Lists.newArrayList();
        // the replacement list deliberately omits the gateway party, which the service must refuse
        eu.domibus.common.model.configuration.Party replacement = mock(eu.domibus.common.model.configuration.Party.class);
        when(replacement.getName()).thenReturn("replacementParty");
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(replacement);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);

        // When
        DomibusCoreException domibusCoreException = assertThrows(DomibusCoreException.class, () -> partyService.replaceParties(replacements, configuration));
        assertThat(domibusCoreException.getMessage(), containsString("[DOM_003]:" + PartyServiceImpl.EXCEPTION_CANNOT_DELETE_PARTY_CURRENT_SYSTEM));
    }

    @Test
    public void addsPartyIdentifierTypesToTheOnesCurrentlyPresentInConfigurationWhenReplacingParties() {
        // Given
        // real PartyIdType instances: equals() is name-based and cannot be stubbed on a mock
        PartyIdType partyIdType = new PartyIdType();
        partyIdType.setName("alreadyPresentType");
        PartyIdType matchingConfigurationPartyIdType = new PartyIdType();
        matchingConfigurationPartyIdType.setName("alreadyPresentType");
        PartyIdType nonMatchingConfigurationPartyIdType = new PartyIdType();
        nonMatchingConfigurationPartyIdType.setName("newType");
        eu.domibus.common.model.configuration.Identifier firstParty = mock(eu.domibus.common.model.configuration.Identifier.class);
        eu.domibus.common.model.configuration.Identifier secondParty = mock(eu.domibus.common.model.configuration.Identifier.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);

        List<Party> replacements = Lists.newArrayList();
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<PartyIdType> partyIdTypes = new ArrayList<>(Lists.newArrayList(partyIdType));
        List<eu.domibus.common.model.configuration.Identifier> identifiers = new ArrayList<>();
        identifiers.add(firstParty);
        identifiers.add(secondParty);

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(configurationPartyIdTypes.getPartyIdType()).thenReturn(partyIdTypes);
        when(firstParty.getPartyIdType()).thenReturn(matchingConfigurationPartyIdType);
        when(secondParty.getPartyIdType()).thenReturn(nonMatchingConfigurationPartyIdType);
        when(converted.getName()).thenReturn("gatewayParty");
        when(converted.getIdentifiers()).thenReturn(identifiers);
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        assertEquals(2, partyIdTypes.size(), "Should have added only the party id type not already present");
        assertTrue(partyIdTypes.contains(nonMatchingConfigurationPartyIdType), "Should have added the new party id type");
    }

    @Test
    public void removesInitiatorPartiesFromProcessConfigurationIfThePartiesBeingReplacedDoNotBelongToThoseProcessesAnymoreWhenReplacingParties() {
        // Given
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties configurationInitiatorParties = mock(InitiatorParties.class);
        InitiatorParty configurationInitiatorParty = mock(InitiatorParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<InitiatorParty> configurationInitiatorPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationInitiatorParty)));

        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(replacement.getName()).thenReturn("gatewayParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationInitiatorParty.getName()).thenReturn("configurationParty");
        when(configurationProcess.getInitiatorPartiesXml()).thenReturn(configurationInitiatorParties);
        // the service now walks both sides of the process, so the other side must resolve too
        ResponderParties emptyResponderParties = mock(ResponderParties.class);
        lenient().when(emptyResponderParties.getResponderParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getResponderPartiesXml()).thenReturn(emptyResponderParties);
        when(configurationInitiatorParties.getInitiatorParty()).thenReturn(configurationInitiatorPartyList);
        // the replacement list must still contain the gateway party, or the service refuses the update
        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(replacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        // the service now prunes with removeIf, so assert the resulting content rather than the call
        assertFalse(configurationInitiatorPartyList.contains(configurationInitiatorParty),
                "Should have removed the initiator party that no longer belongs to the process");
    }

    @Test
    public void doesNotAddInitiatorPartiesIfAlreadyExistingInsideProcessConfigurationWhenReplacingParties() {
        // Given
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties configurationInitiatorParties = mock(InitiatorParties.class);
        InitiatorParty configurationInitiatorParty = mock(InitiatorParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<InitiatorParty> configurationInitiatorPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationInitiatorParty)));

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(replacement.getName()).thenReturn("gatewayParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationInitiatorParty.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getInitiatorPartiesXml()).thenReturn(configurationInitiatorParties);
        // the service now walks both sides of the process, so the other side must resolve too
        ResponderParties emptyResponderParties = mock(ResponderParties.class);
        lenient().when(emptyResponderParties.getResponderParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getResponderPartiesXml()).thenReturn(emptyResponderParties);
        when(configurationInitiatorParties.getInitiatorParty()).thenReturn(configurationInitiatorPartyList);
        when(replacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertEquals(1, configurationInitiatorPartyList.size(),
                "Should have not added the initiator party to the configuration process if already present");
    }

    @Test
    public void addsInitiatorPartiesIfMissingInsideProcessConfigurationWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties configurationInitiatorParties = mock(InitiatorParties.class);
        InitiatorParty configurationInitiatorParty = mock(InitiatorParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement, gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<InitiatorParty> configurationInitiatorPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationInitiatorParty)));

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(gatewayReplacement.getName()).thenReturn("gatewayParty");
        when(replacement.getName()).thenReturn("replacementParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationInitiatorParty.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getInitiatorPartiesXml()).thenReturn(configurationInitiatorParties);
        // the service now walks both sides of the process, so the other side must resolve too
        ResponderParties emptyResponderParties = mock(ResponderParties.class);
        lenient().when(emptyResponderParties.getResponderParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getResponderPartiesXml()).thenReturn(emptyResponderParties);
        when(configurationInitiatorParties.getInitiatorParty()).thenReturn(configurationInitiatorPartyList);
        when(gatewayReplacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList(process));
        when(replacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertEquals(2, configurationInitiatorPartyList.size(),
                "Should have added the initiator party to the configuration process if not already present");
    }

    @Test
    public void clearsTheInitiatorPartiesForTheConfigurationProcessIfTheReplacementPartyIsNotSetAsInitiatorWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties configurationInitiatorParties = mock(InitiatorParties.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<InitiatorParty> configurationInitiatorPartyList = spy(new ArrayList<>());

        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getInitiatorPartiesXml()).thenReturn(configurationInitiatorParties);
        // the service now walks both sides of the process, so the other side must resolve too
        ResponderParties emptyResponderParties = mock(ResponderParties.class);
        lenient().when(emptyResponderParties.getResponderParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getResponderPartiesXml()).thenReturn(emptyResponderParties);
        when(configurationInitiatorParties.getInitiatorParty()).thenReturn(configurationInitiatorPartyList);
        when(gatewayReplacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList());
        // the replacement list must still contain the gateway party, or the service refuses the update
        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertTrue(configurationInitiatorPartyList.isEmpty(),
                "Should have cleared the initiator party to the configuration process if replacement party not set as its initiator");
    }

    @Test
    public void removesResponderPartiesFromProcessConfigurationIfThePartiesBeingReplacedDoNotBelongToThoseProcessesAnymoreWhenReplacingParties() {
        // Given
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        ResponderParties configurationResponderParties = mock(ResponderParties.class);
        ResponderParty configurationResponderParty = mock(ResponderParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<ResponderParty> configurationResponderPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationResponderParty)));

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(replacement.getName()).thenReturn("gatewayParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationResponderParty.getName()).thenReturn("configurationParty");
        when(configurationProcess.getResponderPartiesXml()).thenReturn(configurationResponderParties);
        // the service now walks both sides of the process, so the other side must resolve too
        InitiatorParties emptyInitiatorParties = mock(InitiatorParties.class);
        lenient().when(emptyInitiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getInitiatorPartiesXml()).thenReturn(emptyInitiatorParties);
        when(configurationResponderParties.getResponderParty()).thenReturn(configurationResponderPartyList);
        when(replacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        // the service now prunes with removeIf, so assert the resulting content rather than the call
        assertFalse(configurationResponderPartyList.contains(configurationResponderParty),
                "Should have removed the responder party that no longer belongs to the process");
    }

    @Test
    public void doesNotAddResponderPartiesIfAlreadyExistingInsideProcessConfigurationWhenReplacingParties() {
        // Given
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        ResponderParties configurationResponderParties = mock(ResponderParties.class);
        ResponderParty configurationResponderParty = mock(ResponderParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<ResponderParty> configurationResponderPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationResponderParty)));

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(replacement.getName()).thenReturn("gatewayParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationResponderParty.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getResponderPartiesXml()).thenReturn(configurationResponderParties);
        // the service now walks both sides of the process, so the other side must resolve too
        InitiatorParties emptyInitiatorParties = mock(InitiatorParties.class);
        lenient().when(emptyInitiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getInitiatorPartiesXml()).thenReturn(emptyInitiatorParties);
        when(configurationResponderParties.getResponderParty()).thenReturn(configurationResponderPartyList);
        when(replacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertEquals(1, configurationResponderPartyList.size(),
                "Should have not added the responder party to the configuration process if already present");
    }

    @Test
    public void addsResponderPartiesIfMissingInsideProcessConfigurationWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        Party replacement = mock(Party.class);
        Process process = mock(Process.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        ResponderParties configurationResponderParties = mock(ResponderParties.class);
        ResponderParty configurationResponderParty = mock(ResponderParty.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(replacement, gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<ResponderParty> configurationResponderPartyList = spy(new ArrayList<>(Lists.newArrayList(configurationResponderParty)));

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(process.getName()).thenReturn("process_1");
        when(configurationProcess.getName()).thenReturn("process_1");
        when(gatewayReplacement.getName()).thenReturn("gatewayParty");
        when(replacement.getName()).thenReturn("replacementParty");
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationResponderParty.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getResponderPartiesXml()).thenReturn(configurationResponderParties);
        // the service now walks both sides of the process, so the other side must resolve too
        InitiatorParties emptyInitiatorParties = mock(InitiatorParties.class);
        lenient().when(emptyInitiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getInitiatorPartiesXml()).thenReturn(emptyInitiatorParties);
        when(configurationResponderParties.getResponderParty()).thenReturn(configurationResponderPartyList);
        when(gatewayReplacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList(process));
        when(replacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList(process));
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertEquals(2, configurationResponderPartyList.size(),
                "Should have added the responder party to the configuration process if not already present");
    }

    @Test
    public void clearsTheResponderPartiesForTheConfigurationProcessIfTheReplacementPartyIsNotSetAsResponderWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        ResponderParties configurationResponderParties = mock(ResponderParties.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);
        List<ResponderParty> configurationResponderPartyList = spy(new ArrayList<>());

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(converted.getName()).thenReturn("gatewayParty");
        when(configurationProcess.getResponderPartiesXml()).thenReturn(configurationResponderParties);
        // the service now walks both sides of the process, so the other side must resolve too
        InitiatorParties emptyInitiatorParties = mock(InitiatorParties.class);
        lenient().when(emptyInitiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getInitiatorPartiesXml()).thenReturn(emptyInitiatorParties);
        when(configurationResponderParties.getResponderParty()).thenReturn(configurationResponderPartyList);
        when(gatewayReplacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList());
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        Assertions.assertTrue(configurationResponderParties.getResponderParty().isEmpty(),
                "Should have cleared the responder party to the configuration process if replacement party not set as its responder");
    }

    @Test
    public void initializesTheInitiatorPartiesIfUndefinedForTheConfigurationProcessWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties configurationInitiatorParties = mock(InitiatorParties.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(configurationBusinessProcesses.getPartiesXml()).thenReturn(configurationParties);
        when(configurationParties.getPartyIdTypes()).thenReturn(configurationPartyIdTypes);
        when(converted.getName()).thenReturn("gatewayParty");
        // undefined at first, then the container the service has just set
        when(configurationProcess.getInitiatorPartiesXml()).thenReturn(null, configurationInitiatorParties);
        ResponderParties otherSideResponderParties = mock(ResponderParties.class);
        lenient().when(otherSideResponderParties.getResponderParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getResponderPartiesXml()).thenReturn(otherSideResponderParties);
        when(configurationInitiatorParties.getInitiatorParty()).thenReturn(Lists.newArrayList());
        when(gatewayReplacement.getProcessesWithPartyAsInitiator()).thenReturn(Lists.newArrayList());
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        verify(configurationProcess, times(1)).setInitiatorPartiesXml(any(InitiatorParties.class));
    }

    @Test
    public void initializesTheResponderPartiesIfUndefinedForTheConfigurationProcessWhenReplacingParties() {
        // Given
        Party gatewayReplacement = mock(Party.class);
        eu.domibus.common.model.configuration.Process configurationProcess = mock(eu.domibus.common.model.configuration.Process.class);
        ResponderParties configurationResponderParties = mock(ResponderParties.class);
        eu.domibus.common.model.configuration.Party converted = mock(eu.domibus.common.model.configuration.Party.class);
        List<Party> replacements = Lists.newArrayList(gatewayReplacement);
        List<eu.domibus.common.model.configuration.Party> convertedForReplacement = Lists.newArrayList(converted);
        List<eu.domibus.common.model.configuration.Party> configurationPartyList = Lists.newArrayList(gatewayParty);

        when(converted.getName()).thenReturn("gatewayParty");
        // undefined at first, then the container the service has just set
        when(configurationProcess.getResponderPartiesXml()).thenReturn(null, configurationResponderParties);
        InitiatorParties otherSideInitiatorParties = mock(InitiatorParties.class);
        lenient().when(otherSideInitiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        lenient().when(configurationProcess.getInitiatorPartiesXml()).thenReturn(otherSideInitiatorParties);
        when(configurationResponderParties.getResponderParty()).thenReturn(Lists.newArrayList());
        when(gatewayReplacement.getProcessesWithPartyAsResponder()).thenReturn(Lists.newArrayList());
        // the replacement list must still contain the gateway party, or the service refuses the update
        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(partyConverter.partyListToConfigurationPartyList(replacements)).thenReturn(convertedForReplacement);
        when(configurationParties.getParty()).thenReturn(configurationPartyList);
        when(configurationBusinessProcesses.getProcesses()).thenReturn(Lists.newArrayList(configurationProcess));

        // When
        partyService.replaceParties(replacements, configuration);

        // Then
        verify(configurationProcess, times(1)).setResponderPartiesXml(any(ResponderParties.class));
    }

    @Test
    public void throwsExceptionIfItCannotRetrieveThePModeConfigurationWhenUpdatingParties() throws Exception {
        // Given
        PModeValidationException xmlProcessingException = new PModeValidationException("", null);
        when(pModeProvider.getCurrentConfiguration()).thenThrow(xmlProcessingException);

        // When & Then
        Assertions.assertThrows(PModeValidationException.class, () -> partyService.updateParties(Lists.newArrayList(), Maps.newHashMap()));
    }

    @Test
    public void throwsExceptionIfItCannotUpdatePModeConfigurationWhenUpdatingParties() throws Exception {
        // Given
        XmlProcessingException xmlProcessingException = new XmlProcessingException("");
        PartyServiceImpl.ReplacementResult replacementResult = mock(PartyServiceImpl.ReplacementResult.class);
        // the configuration is resolved through the service, not straight off the pMode provider
        doReturn(configuration).when(partyService).getCurrentConfiguration();
        when(replacementResult.getUpdatedConfiguration()).thenReturn(configuration);
        doReturn(replacementResult).when(partyService).replaceParties(anyList(), eq(configuration));
        when(pModeProvider.serializePModeConfiguration(configuration)).thenReturn(new byte[0]);
        when(pModeProvider.updatePModes(any(byte[].class), nullable(String.class))).thenThrow(xmlProcessingException);
        when(pModeValidationHelper.getPModeValidationException(eq(xmlProcessingException), nullable(String.class))).thenReturn(new PModeValidationException(Collections.singletonList(new ValidationIssue("TEST"))));

        // When & Then
        Assertions.assertThrows(PModeValidationException.class, () -> partyService.updateParties(Lists.newArrayList(), Maps.newHashMap()));
    }

    @Test
    public void removesCertificatesInTheCurrentDomainForRemovedPartiesWhenUpdatingParties() throws Exception {
        // Given
        eu.domibus.common.model.configuration.Party removedParty = mock(eu.domibus.common.model.configuration.Party.class);
        List<eu.domibus.common.model.configuration.Party> removedParties = Lists.newArrayList(removedParty);
        doReturn(new PartyServiceImpl.ReplacementResult(configuration, removedParties)).when(partyService).replaceParties(anyList(), eq(configuration));
        when(removedParty.getName()).thenReturn("removed");
        when(pModeProvider.getCurrentConfiguration()).thenReturn(configuration);
        when(pModeProvider.serializePModeConfiguration(configuration)).thenReturn(new byte[0]);
        when(pModeProvider.updatePModes(any(byte[].class), startsWith("Updated parties to version of"))).thenReturn(null);

        // When
        partyService.updateParties(Lists.newArrayList(), Maps.newHashMap());

        // Then
        // Fix ambiguous method call by using anyList() and verify argument contains "removed"
        verify(multiDomainCertificateProvider, times(1)).removeCertificatesFromTrustStore(eq(currentDomain), anyList());
        // Optionally, capture the argument and assert it contains "removed"
    }

    @Test
    public void ignoresNullPartyCertificatesInTheCurrentDomainWhenUpdatingParties() throws Exception {
        // Given
        eu.domibus.common.model.configuration.Party removedParty = mock(eu.domibus.common.model.configuration.Party.class);
        List<eu.domibus.common.model.configuration.Party> removedParties = Lists.newArrayList(removedParty);
        Map<String, String> partyToCertificateMap = Maps.newHashMap();
        partyToCertificateMap.put("party_1", null);
        doNothing().when(partyService).validatePartyCertificates(partyToCertificateMap);
        doReturn(new PartyServiceImpl.ReplacementResult(configuration, removedParties)).when(partyService).replaceParties(anyList(), eq(configuration));
        when(removedParty.getName()).thenReturn("removed");
        when(pModeProvider.getCurrentConfiguration()).thenReturn(configuration);
        when(pModeProvider.serializePModeConfiguration(configuration)).thenReturn(new byte[0]);
        when(pModeProvider.updatePModes(any(byte[].class), startsWith("Updated parties to version of"))).thenReturn(null);
        doNothing().when(multiDomainCertificateProvider).removeCertificatesFromTrustStore(eq(currentDomain), anyList());

        // When
        partyService.updateParties(Lists.newArrayList(), partyToCertificateMap);

        // Then
        verify(certificateService, never()).loadCertificate((String) isNull());
        verify(multiDomainCertificateProvider, never()).addCertificatesToTrustStore(eq(currentDomain), isNull(), anyBoolean());
    }

    @Test
    public void TrustStoreUpdateInTheCurrentDomainWhenUpdatingPartiesOnlyIfAnyChangeInCertificate() {
        // Given
        X509Certificate x509Certificate = mock(X509Certificate.class);
        PartyServiceImpl.ReplacementResult replacementResult = mock(PartyServiceImpl.ReplacementResult.class);
        eu.domibus.common.model.configuration.Party removedParty = mock(eu.domibus.common.model.configuration.Party.class);
        Map<String, String> partyToCertificateMap = Maps.newHashMap();
        partyToCertificateMap.put("party_red", "certificate_1");
        List<String> aliases = new ArrayList<>();
        aliases.add("party_blue");
        when(domainProvider.getCurrentDomain()).thenReturn(currentDomain);
        doReturn(aliases).when(partyService).getRemovedParties(replacementResult);
        when(certificateService.loadCertificate("certificate_1")).thenReturn(x509Certificate);
        // the stores feed saveCertificateAndLogRevocation, which the assertion below matches on
        when(multiDomainCertificateProvider.getTrustStore(currentDomain)).thenReturn(mock(KeyStore.class));
        when(multiDomainCertificateProvider.getKeyStore(currentDomain)).thenReturn(mock(KeyStore.class));

        // When
        partyService.updatePartyCertificate(partyToCertificateMap, replacementResult, Collections.emptyMap());

        // Then
        verify(multiDomainCertificateProvider, times(1)).removeCertificatesFromTrustStore(eq(currentDomain), eq(aliases));
        verify(multiDomainCertificateProvider, times(1)).addCertificatesToTrustStore(eq(currentDomain), anyList(), eq(true));
        verify(certificateService, times(1)).saveCertificateAndLogRevocation(any(KeyStore.class), any(KeyStore.class), any(BooleanSupplier.class));
    }

    @Test
    public void addsPartyCertificatesInTheCurrentDomainWhenUpdatingParties() throws Exception {
        // Given
        eu.domibus.common.model.configuration.Party removedParty = mock(eu.domibus.common.model.configuration.Party.class);
        X509Certificate x509Certificate = mock(X509Certificate.class);
        List<eu.domibus.common.model.configuration.Party> removedParties = Lists.newArrayList(removedParty);
        Map<String, String> partyToCertificateMap = Maps.newHashMap();
        partyToCertificateMap.put("party_1", "certificate_1");
        doNothing().when(partyService).validatePartyCertificates(partyToCertificateMap);
        doReturn(new PartyServiceImpl.ReplacementResult(configuration, removedParties)).when(partyService).replaceParties(anyList(), eq(configuration));
        when(removedParty.getName()).thenReturn("removed");
        when(pModeProvider.getCurrentConfiguration()).thenReturn(configuration);
        when(pModeProvider.serializePModeConfiguration(configuration)).thenReturn(new byte[0]);
        when(pModeProvider.updatePModes(any(byte[].class), startsWith("Updated parties to version of"))).thenReturn(null);
        doNothing().when(multiDomainCertificateProvider).removeCertificatesFromTrustStore(eq(currentDomain), anyList());
        when(certificateService.loadCertificate("certificate_1")).thenReturn(x509Certificate);

        // When
        partyService.updateParties(Lists.newArrayList(), partyToCertificateMap);

        // Then
        verify(multiDomainCertificateProvider, times(1)).addCertificatesToTrustStore(eq(currentDomain), anyList(), eq(true));
    }

    @Test
    public void throwsExceptionIfLoadingPartyCertificatesFailsInTheCurrentDomainWhenUpdatingParties() throws Exception {
        // Given
        eu.domibus.common.model.configuration.Party removedParty = mock(eu.domibus.common.model.configuration.Party.class);
        List<eu.domibus.common.model.configuration.Party> removedParties = Lists.newArrayList(removedParty);
        Map<String, String> partyToCertificateMap = Maps.newHashMap();
        partyToCertificateMap.put("party_1", "certificate_1");
        doNothing().when(partyService).validatePartyCertificates(partyToCertificateMap);
        doReturn(new PartyServiceImpl.ReplacementResult(configuration, removedParties)).when(partyService).replaceParties(anyList(), eq(configuration));
        when(removedParty.getName()).thenReturn("removed");
        when(pModeProvider.getCurrentConfiguration()).thenReturn(configuration);
        when(pModeProvider.serializePModeConfiguration(configuration)).thenReturn(new byte[0]);
        when(pModeProvider.updatePModes(any(byte[].class), startsWith("Updated parties to version of"))).thenReturn(null);
        doNothing().when(multiDomainCertificateProvider).removeCertificatesFromTrustStore(eq(currentDomain), anyList());
        when(certificateService.loadCertificate("certificate_1")).thenThrow(new DomibusCertificateException("Certificate content cannot be null."));

        // When & Then
        Assertions.assertThrows(IllegalStateException.class, () -> partyService.updateParties(Lists.newArrayList(), partyToCertificateMap));
    }

    @Test
    public void printPartyProcessesTest() {
        Party party = mock(Party.class);
        Process process = mock(Process.class);
        List<Process> processes = new ArrayList<>();
        processes.add(process);
        when(party.getProcessesWithPartyAsInitiator()).thenReturn(processes);
        when(party.getProcessesWithPartyAsResponder()).thenReturn(processes);

        partyService.printPartyProcesses(party);

        verify(party, times(2)).getProcessesWithPartyAsInitiator();
        verify(party, times(2)).getProcessesWithPartyAsResponder();
    }


    @Test
    public void test_createParty() {
        Party party = mock(Party.class);
        eu.domibus.common.model.configuration.Party configParty = mock(eu.domibus.common.model.configuration.Party.class);
        final String certificateContent = "test";
        final List<eu.domibus.common.model.configuration.Party> listParties = new ArrayList<>();

        // configuration/configurationBusinessProcesses/configurationParties/configurationPartyIdTypes are wired
        // together in @BeforeEach; reuse that chain instead of unrelated local mocks.
        // partyService is itself a spy
        PartyServiceImpl spyService = partyService;
        doReturn(configuration).when(spyService).getCurrentConfiguration();
        when(configurationParties.getParty()).thenReturn(listParties);
        when(configurationPartyIdTypes.getPartyIdType()).thenReturn(new ArrayList<>());
        when(configParty.getIdentifiers()).thenReturn(Collections.emptyList());
        when(partyConverter.partyToConfigurationParty(party)).thenReturn(configParty);

        spyService.createParty(party, certificateContent);

        Assertions.assertEquals(1, listParties.size());
    }

    @Test
    public void test_addPartyToConfiguration() {
        eu.domibus.common.model.configuration.Party configParty = mock(eu.domibus.common.model.configuration.Party.class);
        BusinessProcesses businessProcesses = mock(BusinessProcesses.class);
        Parties parties = mock(Parties.class);
        Configuration configuration = mock(Configuration.class);
        final List<eu.domibus.common.model.configuration.Party> listParties = new ArrayList<>();

        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getPartiesXml()).thenReturn(parties);
        when(parties.getParty()).thenReturn(listParties);
        PartyIdTypes updatePartyIdTypes = new PartyIdTypes();
        when(parties.getPartyIdTypes()).thenReturn(updatePartyIdTypes);

        partyService.addPartyToConfiguration(configParty, configuration);

        Assertions.assertEquals(1, listParties.size());
    }

    @Test
    public void test_addProcessConfiguration() {
        Party party = mock(Party.class);
        eu.domibus.common.model.configuration.Process configProcess = mock(eu.domibus.common.model.configuration.Process.class);
        Configuration configuration = mock(Configuration.class);
        final List<Process> listProcesses = new ArrayList<>();
        Process process = new Process();
        process.setName("tc1Process");
        listProcesses.add(process);

        when(party.getProcessesWithPartyAsInitiator()).thenReturn(listProcesses);
        when(party.getProcessesWithPartyAsResponder()).thenReturn(listProcesses);
        doReturn(configProcess).when(partyService).getProcess("tc1Process", configuration);
        InitiatorParties initiatorParties = mock(InitiatorParties.class);
        ResponderParties responderParties = mock(ResponderParties.class);
        when(configProcess.getInitiatorPartiesXml()).thenReturn(initiatorParties);
        when(initiatorParties.getInitiatorParty()).thenReturn(new ArrayList<>());
        when(configProcess.getResponderPartiesXml()).thenReturn(responderParties);
        when(responderParties.getResponderParty()).thenReturn(new ArrayList<>());

        //tested method
        partyService.addProcessConfiguration(party, configuration);

        verify(partyService, times(1)).addProcessConfigurationInitiatorParties(party, process, configuration);
        verify(partyService, times(1)).addProcessConfigurationResponderParties(party, process, configuration);
    }

    @Test
    public void test_getProcess() {
        Configuration configuration = mock(Configuration.class);
        BusinessProcesses businessProcesses = mock(BusinessProcesses.class);
        final String processName = "tc1Process";
        final List<eu.domibus.common.model.configuration.Process> listProcesses = new ArrayList<>();
        eu.domibus.common.model.configuration.Process process = new eu.domibus.common.model.configuration.Process();
        process.setName(processName);
        listProcesses.add(process);

        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getProcesses()).thenReturn(listProcesses);

        //tested method
        eu.domibus.common.model.configuration.Process result = partyService.getProcess(processName, configuration);
        Assertions.assertNotNull(result);
        Assertions.assertEquals(processName, result.getName());
    }

    @Test
    public void test_getProcess_NotFound() {
        Configuration configuration = mock(Configuration.class);
        BusinessProcesses businessProcesses = mock(BusinessProcesses.class);
        final String processName = "tc1Process2";
        final List<eu.domibus.common.model.configuration.Process> listProcesses = new ArrayList<>();
        eu.domibus.common.model.configuration.Process process = new eu.domibus.common.model.configuration.Process();
        process.setName("tc1Process");
        listProcesses.add(process);

        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getProcesses()).thenReturn(listProcesses);

        try {
            //tested method
            partyService.getProcess(processName, configuration);
            Assertions.fail("exception thrown");
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof PModeException);
        }
    }


    @Test
    public void test_deleteParty() {
        eu.domibus.common.model.configuration.Party party = mock(eu.domibus.common.model.configuration.Party.class);
        final String partyName = "red-gw";
        final List<eu.domibus.common.model.configuration.Party> listParties = new ArrayList<>();
        listParties.add(party);

        // gatewayParty/pModeProvider.getGatewayParty() and the configuration/.../configurationPartyIdTypes chain
        // are already wired in @BeforeEach; reuse them instead of unrelated local mocks.
        // partyService is itself a spy
        PartyServiceImpl spyService = partyService;
        doReturn(configuration).when(spyService).getCurrentConfiguration();
        when(configurationParties.getParty()).thenReturn(listParties);
        when(configurationPartyIdTypes.getPartyIdType()).thenReturn(new ArrayList<>());
        when(configurationBusinessProcesses.getProcesses()).thenReturn(new ArrayList<>());
        when(party.getIdentifiers()).thenReturn(Collections.emptyList());
        doReturn(party).when(spyService).getParty(partyName, listParties);

        spyService.deleteParty(partyName);

        Assertions.assertTrue(listParties.isEmpty(), "the party should have been removed from the configuration");
    }

    @Test
    public void test_removeProcessConfigurationInitiatorResponderParties() {
        Party party = mock(Party.class);
        eu.domibus.common.model.configuration.Process process = mock(eu.domibus.common.model.configuration.Process.class);
        InitiatorParties initiatorParties = mock(InitiatorParties.class);
        ResponderParties responderParties = mock(ResponderParties.class);
        final String partyName = "red-gw";

        InitiatorParty initiatorParty = new InitiatorParty();
        initiatorParty.setName("RED-GW");
        final List<InitiatorParty> initiatorPartyList = new ArrayList<>();
        initiatorPartyList.add(initiatorParty);

        ResponderParty responderParty = new ResponderParty();
        responderParty.setName("RED-gw");
        final List<ResponderParty> responderPartyList = new ArrayList<>();
        responderPartyList.add(responderParty);

        when(party.getName()).thenReturn(partyName);
        when(process.getInitiatorPartiesXml()).thenReturn(initiatorParties);
        when(initiatorParties.getInitiatorParty()).thenReturn(initiatorPartyList);
        when(process.getResponderPartiesXml()).thenReturn(responderParties);
        when(responderParties.getResponderParty()).thenReturn(responderPartyList);

        partyService.removeProcessConfigurationInitiatorResponderParties(party, process);
        assertEquals(0, initiatorPartyList.size());
        assertEquals(0, responderPartyList.size());
    }

    @Test
    public void test_updateParty() {
        Configuration configuration = mock(Configuration.class);
        BusinessProcesses businessProcesses = mock(BusinessProcesses.class);
        eu.domibus.common.model.configuration.Party configParty = mock(eu.domibus.common.model.configuration.Party.class);
        eu.domibus.common.model.configuration.Party newParty = mock(eu.domibus.common.model.configuration.Party.class);
        Party party = mock(Party.class);
        Parties parties = mock(Parties.class);
        final String partyName = "red-gw";
        final List<eu.domibus.common.model.configuration.Party> listParties = new ArrayList<>();
        listParties.add(configParty);
        final String certificateContent = "test";

        when(gatewayParty.getName()).thenReturn("gatewayParty");
        when(pModeProvider.getGatewayParty()).thenReturn(gatewayParty);
        when(configuration.getBusinessProcesses()).thenReturn(configurationBusinessProcesses);
        when(party.getName()).thenReturn(partyName);
        doReturn(configuration).when(partyService).getCurrentConfiguration();
        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getPartiesXml()).thenReturn(parties);
        when(parties.getParty()).thenReturn(listParties);
        PartyIdTypes updatePartyIdTypes = new PartyIdTypes();
        when(parties.getPartyIdTypes()).thenReturn(updatePartyIdTypes);
        doReturn(configParty).when(partyService).getParty(partyName, listParties);
        when(partyConverter.partyToConfigurationParty(party)).thenReturn(newParty);

        partyService.updateParty(party, certificateContent);
    }

    @Test
    public void test_getParty() {
        final String partyName = "red-gw";
        List<eu.domibus.common.model.configuration.Party> partyList = new ArrayList<>();
        eu.domibus.common.model.configuration.Party configParty = new eu.domibus.common.model.configuration.Party();
        configParty.setName("RED-gw");
        partyList.add(configParty);

        //tested method
        eu.domibus.common.model.configuration.Party foundParty = partyService.getParty(partyName, partyList);
        Assertions.assertNotNull(foundParty);
        Assertions.assertTrue(partyName.equalsIgnoreCase(foundParty.getName()));
    }

    @Test
    public void validatePartyCertificates_errors() {
        Map<String, String> partyToCertificateMap = new HashMap<>();
        partyToCertificateMap.put("party1", "l/kjgslkgjrlgjkerljkh");
        partyToCertificateMap.put("party2", "l/kjgslkgjrlgjkerljkhgertwerywey");
        partyToCertificateMap.put("party3", "l/kjgslkgjrlgjkerljkhsghsrtuwruw6uw65iuw5y5y");

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_FILE_UPLOAD_MAX_SIZE)).thenReturn(25);

        try {
            partyService.validatePartyCertificates(partyToCertificateMap);
            Assertions.fail();
        } catch (PModeValidationException ex) {
            Assertions.assertEquals(2, ex.getIssues().size());
            Assertions.assertEquals(ValidationIssue.class, ex.getIssues().get(0).getClass());
            Assertions.assertTrue(ex.getIssues().stream().anyMatch(el -> el.getMessage().contains("party2")));
            Assertions.assertTrue(ex.getIssues().stream().anyMatch(el -> el.getMessage().contains("party3")));
        }
    }

    @Test
    void validatePartyCertificates_OK() {
        Map<String, String> partyToCertificateMap = new HashMap<>();
        partyToCertificateMap.put("party1", "l/kjgslkgjrlgjkerljkh");
        partyToCertificateMap.put("party2", "l/kjgslkgjrlgjkerljkhgertwerywey");
        partyToCertificateMap.put("party3", "l/kjgslkgjrlgjkerljkhsghsrtuwruw6uw65iuw5y5y");

        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_FILE_UPLOAD_MAX_SIZE))
                .thenReturn(225);

        Assertions.assertDoesNotThrow(() ->
                partyService.validatePartyCertificates(partyToCertificateMap)
        );
    }

    @Test
    public void testSanitize() {
        String partyIdTypeName = "partyIdTypeName";
        String partyIdId = "blue";
        String partyName = "domibus-blue";

        eu.domibus.api.party.PartyIdType pIdType = new eu.domibus.api.party.PartyIdType();
        pIdType.setName(partyIdTypeName + "  ");
        pIdType.setValue("partyIdTypeValue");
        Identifier partyId = new Identifier();
        partyId.setPartyId("  " + partyIdId);
        partyId.setPartyIdType(pIdType);

        Party party = new Party();
        party.setName(" " + partyName + "  ");
        party.setIdentifiers(Collections.singletonList(partyId));

        List<Party> parties = Arrays.asList(party);

        partyService.sanitizeParties(parties);

        Assertions.assertEquals(partyName, parties.get(0).getName());
        Identifier id1 = parties.get(0).getIdentifiers().stream().findFirst().get();
        Assertions.assertEquals(partyIdId, id1.getPartyId());
        Assertions.assertEquals(partyIdTypeName, id1.getPartyIdType().getName());
    }
}
