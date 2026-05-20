package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Process;
import eu.domibus.common.model.configuration.*;
import eu.domibus.core.message.pull.PullProcessValidator;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @author Catalin Enache
 * @since 4.2
 * <p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BusinessProcessValidatorTest {

    @InjectMocks
    BusinessProcessValidator businessProcessValidator;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    PullProcessValidator pullProcessValidator;

    @Test
    @Disabled("EDELIVERY-16641")
    public void validate_test(final @Mock Configuration configuration, final @Mock BusinessProcesses businessProcesses) throws NoSuchFieldException, IllegalAccessException {
        final String processName = "testProcess";
        final Process process = new Process();
        final Agreement agreement = new Agreement();
        agreement.setName("testAgreement");
        agreement.setValue("testAgreementValue");
        process.setName(processName);

        Field field = process.getClass().getDeclaredField("agreement");
        field.setAccessible(true);
        field.set(process, agreement);

        InitiatorParties initiatorParties = new InitiatorParties();
        InitiatorParty initiatorParty = new InitiatorParty();
        initiatorParty.setName("testInitiatorParty");
        Field field2 = initiatorParties.getClass().getDeclaredField("initiatorParty");
        field2.setAccessible(true);
        field2.set(initiatorParties, Arrays.asList(initiatorParty));
        process.setInitiatorPartiesXml(initiatorParties);

        Field field3 = process.getClass().getDeclaredField("initiatorParties");
        field3.setAccessible(true);
        field3.set(process, new HashSet<>());
        process.setInitiatorPartiesXml(initiatorParties);

        process.setResponderPartiesXml(new ResponderParties());

        when(configuration.getBusinessProcesses()).thenReturn(businessProcesses);

        when(businessProcesses.getProcesses()).thenReturn(Arrays.asList(process));

        when(pModeValidationHelper.createValidationIssue(anyString(), anyString(), anyString())).thenReturn(new ValidationIssue("Agreement of process [%s] not found in business process", ValidationIssue.Level.ERROR));

        //tested method
        final List<ValidationIssue> results = businessProcessValidator.validate(configuration);

        Assertions.assertNotNull(results);
        Assertions.assertEquals(7, results.size());
        verify(pModeValidationHelper).createValidationIssue("Mep [%s] of process [%s] not found in business process meps.", null, processName);
        verify(pModeValidationHelper).createValidationIssue("Mep binding [%s] of process [%s] not found in business process bindings.", null, processName);
        verify(pModeValidationHelper).createValidationIssue("Initiator role [%s] of process [%s] not found in business process roles.", null, processName);
        verify(pModeValidationHelper).createValidationIssue("Responder role [%s] of process [%s] not found in business process roles.", null, processName);
        verify(pModeValidationHelper).createValidationIssue("Initiator party [%s] of process [%s] not found in business process parties", "testInitiatorParty", processName);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testValidateInitiatorPartyIdType(@Mock ValidationIssue issue, @Mock PartyIdType partyIdType,
            @Mock Process process, @Mock Party party,
            @Mock Identifier identifier) {

        Set<PartyIdType> partyIdTypes = new HashSet<>();
        List<Identifier> identifiers = new ArrayList<>();
        Identifier identifier1 = new Identifier();
        PartyIdType partyIdType1 = new PartyIdType();
        partyIdType1.setName("partyIdTypeUrn1");
        PartyIdType partyIdType2 = new PartyIdType();
        partyIdType1.setName("partyIdTypeUrn");
        partyIdTypes.add(partyIdType2);
        identifier1.setPartyIdType(partyIdType1);
        identifiers.add(identifier1);
        Set<Party> validInitiatorParties = new HashSet<>();
        Party party1 = new Party();
        party1.setIdentifiers(identifiers);
        validInitiatorParties.add(party1);

        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(issue);

        //tested method
        businessProcessValidator.validateInitiatorPartyIdType(issues, process, partyIdTypes, validInitiatorParties);
        verify(businessProcessValidator).createIssue(issues, process, party1.getName(), "Initiator Party's [%s] partyIdType of process [%s] not found in business process partyId types");

    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testValidateResponderPartyIdType(@Mock ValidationIssue issue, @Mock PartyIdType partyIdType,
            @Mock Process process, @Mock Party party,
            @Mock Identifier identifier) {

        Set<PartyIdType> partyIdTypes = new HashSet<>();
        List<Identifier> identifiers = new ArrayList<>();
        Identifier identifier1 = new Identifier();
        PartyIdType partyIdType1 = new PartyIdType();
        partyIdType1.setName("partyIdTypeUrn1");
        PartyIdType partyIdType2 = new PartyIdType();
        partyIdType1.setName("partyIdTypeUrn");
        partyIdTypes.add(partyIdType2);
        identifier1.setPartyIdType(partyIdType1);
        identifiers.add(identifier1);
        Set<Party> validResponderParties = new HashSet<>();
        Party party1 = new Party();
        party1.setIdentifiers(identifiers);
        validResponderParties.add(party1);

        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(issue);

        //tested method
        businessProcessValidator.validateResponderPartyIdType(issues, process, partyIdTypes, validResponderParties);
        verify(businessProcessValidator).createIssue(issues, process, party1.getName(), "Responder Party's [%s] partyIdType of process [%s] not found in business process partyId types");

    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_validateResponderParties(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock PartyIdType partyIdType,
            final @Mock Party validResponderParty,
            final @Mock ResponderParties responderPartiesXml,
            final @Mock ResponderParty responderParty
    ) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        Set<PartyIdType> partyIdTypes = new HashSet<>();
        partyIdTypes.add(partyIdType);
        List<ResponderParty> allResponderParties = new ArrayList<>();
        allResponderParties.add(responderParty);
        Set<Party> validResponderParties = new HashSet<>();
        validResponderParties.add(validResponderParty);
        ;
        when(process.getResponderParties()).thenReturn(validResponderParties);
        when(process.getResponderPartiesXml()).thenReturn(responderPartiesXml);
        when(responderPartiesXml.getResponderParty()).thenReturn(allResponderParties);
        when(responderParty.getName()).thenReturn("RED_GW");
        when(validResponderParty.getName()).thenReturn("red_gw");

        //tested method
        businessProcessValidator.validateResponderParties(issues, process, partyIdTypes);
        verify(businessProcessValidator).validateResponderPartyIdType(issues, process, partyIdTypes, validResponderParties);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_checkPartyIdentifiers(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock PartyIdType partyIdType,
            final @Mock Party party,
            final @Mock Identifier identifier) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        Set<PartyIdType> partyIdTypes = new HashSet<>();
        List<Identifier> identifiers = new ArrayList<>();
        identifiers.add(identifier);
        final String message = "test message";
        final String partyName = "test party";
        when(party.getIdentifiers()).thenReturn(identifiers);
        when(party.getName()).thenReturn(partyName);
        when(identifier.getPartyIdType()).thenReturn(partyIdType);

        //tested method
        businessProcessValidator.checkPartyIdentifiers(issues, process, partyIdTypes, party, message);
        verify(businessProcessValidator).createIssue(eq(issues), eq(process), anyString(), anyString());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_validateAgreement(final @Mock Process process) {

        when(process.getAgreement()).thenReturn(null);

        when(pModeValidationHelper.getAttributeValue(process, "agreementXml", String.class)).thenReturn("agreement test");

        //tested method
        businessProcessValidator.validateAgreement(new ArrayList<>(), process);
        verify(businessProcessValidator).createIssue(anyList(), eq(process), anyString(), eq("Agreement [%s] of process [%s] not found in business process agreements."));
    }

    @Test
    public void test_validateLegConfiguration(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock Legs legs,
            final @Mock Leg leg) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);

        Set<LegConfiguration> legConfigurations = new HashSet<>();

        when(process.getLegs()).thenReturn(legConfigurations);

        when(pModeValidationHelper.getAttributeValue(process, "legsXml", Legs.class)).thenReturn(legs);

        when(legs.getLeg()).thenReturn(Collections.singletonList(leg));

        //tested method
        businessProcessValidator.validateLegConfiguration(issues, process);
    }

    @Test
    public void test_validateEmptyLegs(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock Legs legs) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);

        List<Leg> legList = new ArrayList<>();

        when(process.getLegs()).thenReturn(new HashSet<>());

        when(pModeValidationHelper.getAttributeValue(process, "legsXml", Legs.class)).thenReturn(legs);

        when(legs.getLeg()).thenReturn(legList);

        //tested method
        businessProcessValidator.validateLegConfiguration(issues, process);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_validateLegConfigurationWithError(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock LegConfiguration legConfiguration,
            final @Mock Legs legs,
            final @Mock Leg leg,
            final @Mock Leg leg1) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        List<Leg> allLegs = new ArrayList<>();
        allLegs.add(leg);
        allLegs.add(leg1);
        Set<LegConfiguration> validLegs = new HashSet<>();
        validLegs.add(legConfiguration);
        when(process.getLegs()).thenReturn(validLegs);
        when(pModeValidationHelper.getAttributeValue(process, "legsXml", Legs.class)).thenReturn(legs);
        when(legs.getLeg()).thenReturn(allLegs);
        when(leg.getName()).thenReturn("test1");
        when(legConfiguration.getName()).thenReturn("test2");

        //tested method
        businessProcessValidator.validateLegConfiguration(issues, process);
        verify(businessProcessValidator).createIssue(eq(issues), eq(process), anyString(), eq("Leg [%s] of process [%s] not found in business process leg configurations"));
    }

    @Test
    public void test_validateLegConfigurationCaseInsensitive(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock LegConfiguration legConfiguration,
            final @Mock Legs legs,
            final @Mock Leg leg) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        List<Leg> allLegs = new ArrayList<>();
        allLegs.add(leg);
        Set<LegConfiguration> validLegs = new HashSet<>();
        validLegs.add(legConfiguration);
        when(process.getLegs()).thenReturn(validLegs);
        when(pModeValidationHelper.getAttributeValue(process, "legsXml", Legs.class)).thenReturn(legs);
        when(legs.getLeg()).thenReturn(allLegs);
        when(leg.getName()).thenReturn("testServiceCase");
        when(legConfiguration.getName()).thenReturn("TESTSERVICECASE");

        //tested method
        businessProcessValidator.validateLegConfiguration(issues, process);
    }

    @Test
    public void test_validateResponderPartiesCaseInsensitive(final @Mock Process process,
            final @Mock Party validResponderParty,
            final @Mock ValidationIssue validationIssue,
            final @Mock ResponderParties responderPartiesXml,
            final @Mock ResponderParty responderParty
    ) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        List<ResponderParty> allResponderParties = new ArrayList<>();
        allResponderParties.add(responderParty);
        Set<Party> responderParties = new HashSet<>();
        responderParties.add(validResponderParty);
        when(process.getResponderParties()).thenReturn(responderParties);
        when(process.getResponderPartiesXml()).thenReturn(responderPartiesXml);
        when(responderPartiesXml.getResponderParty()).thenReturn(allResponderParties);
        when(responderParty.getName()).thenReturn("RED_GW");
        when(validResponderParty.getName()).thenReturn("red_gw");

        //tested method
        businessProcessValidator.validateResponderParties(issues, process, new HashSet<>());
    }

    @Test
    public void test_validateInitiatorPartiesCaseInsensitive(final @Mock ValidationIssue validationIssue,
            final @Mock Process process,
            final @Mock Party validInitiatorParty,
            final @Mock InitiatorParties initiatorPartiesXml,
            final @Mock InitiatorParty InitiatorParty) {
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(validationIssue);
        List<InitiatorParty> allInitiatorParties = new ArrayList<>();
        allInitiatorParties.add(InitiatorParty);
        Set<Party> initiatorParties = new HashSet<>();
        initiatorParties.add(validInitiatorParty);
        when(process.getInitiatorParties()).thenReturn(initiatorParties);
        when(process.getInitiatorPartiesXml()).thenReturn(initiatorPartiesXml);
        when(initiatorPartiesXml.getInitiatorParty()).thenReturn(allInitiatorParties);
        when(InitiatorParty.getName()).thenReturn("BLUE_GW");
        when(validInitiatorParty.getName()).thenReturn("blue_gw");

        //tested method
        businessProcessValidator.validateInitiatorParties(issues, process, new HashSet<>());
    }

    @Test
    public void validateForbiddenCharacters(@Mock ValidationIssue issue) {
        List<ValidationIssue> issues = new ArrayList<>();
        final String processName = "tcxProcess<img src=http://placekitten.com/155/155>";
        businessProcessValidator.validateForbiddenCharacters(issues, processName, "process name[" + processName + "]");
        assertTrue(issues.size() == 1);
        assertTrue(issues.get(0).getMessage().contains("Forbidden characters '< >' found in the process name"));
    }
}
