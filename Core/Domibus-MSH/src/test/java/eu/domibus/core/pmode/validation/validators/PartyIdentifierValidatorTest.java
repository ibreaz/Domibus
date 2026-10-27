package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.PartyIdType;
import eu.domibus.common.model.configuration.BusinessProcesses;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.Identifier;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.*;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PartyIdentifierValidatorTest {

    @Spy
    @InjectMocks
    PartyIdentifierValidator partyIdentifierValidator;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Mock
    BusinessProcessValidator businessProcessValidator;

    @Test
    public void testValidate(@Mock Configuration pMode, @Mock Party party) {
        List<Party> parties = new ArrayList<>();
        parties.add(party);
        List<ValidationIssue> issues = new ArrayList<>();
        BusinessProcesses businessProcesses = mock(BusinessProcesses.class);
        when(pMode.getBusinessProcesses()).thenReturn(businessProcesses);
        when(businessProcesses.getParties()).thenReturn(parties);

        partyIdentifierValidator.validate(pMode);
        verify(partyIdentifierValidator).validateDuplicatePartyIdentifiers(any(Party.class));
        verify(partyIdentifierValidator).validateForbiddenCharactersInParty(eq(issues), any(Party.class));
    }


    @Test
    public void testValidateDuplicatePartyIdentifiers(@Mock Party party1,
            @Mock Identifier identifier1
    ) {


        List<Identifier> identifiers = new ArrayList<>();

        identifiers.add(identifier1);
        identifiers.add(identifier1);
        when(party1.getName()).thenReturn("blue_gw");
        when(identifier1.getPartyId()).thenReturn("domibus-blue");
        when(party1.getIdentifiers()).thenReturn(identifiers);

        //tested method
        String expectedPartyId = identifier1.getPartyId();
        String expectedPartyName = party1.getName();

        partyIdentifierValidator.validateDuplicatePartyIdentifiers(party1);
        verify(partyIdentifierValidator).createIssue(eq(expectedPartyId), eq(expectedPartyName), anyString());
    }

    @Test
    public void testValidateDuplicateIdentifiersInAllParties(@Mock Party party1,
            @Mock Party party2,
            @Mock Identifier identifier) {


        List<Party> allParties = new ArrayList<>();
        List<Identifier> identifiers = new ArrayList<>();
        identifiers.add(identifier);

        allParties.add(party1);
        allParties.add(party2);

        final String partyId = "domibus-blue";

        when(identifier.getPartyId()).thenReturn(partyId);

        when(party1.getIdentifiers()).thenReturn(identifiers);

        when(identifier.getPartyId()).thenReturn(partyId);

        when(party2.getIdentifiers()).thenReturn(identifiers);
        //tested method
        partyIdentifierValidator.validateDuplicateIdentifiersInAllParties(allParties);
        verify(partyIdentifierValidator).createIssue(eq(partyId), eq(partyId), anyString());
    }

    @Test
    public void testGetDuplicateIdentifiers(@Mock Party party1,
            @Mock Party party2,
            @Mock Identifier identifier) {


        List<Party> allParties = new ArrayList<>();

        List<Identifier> identifiers = new ArrayList<>();
        identifiers.add(identifier);
        Set<Identifier> identifierSet = new HashSet<>(identifiers);
        allParties.add(party1);
        allParties.add(party2);

        List<Identifier> identifierList = partyIdentifierValidator.getDuplicateIdentifiers(identifierSet, party1);
        Assertions.assertNotNull(identifierList);
    }

    @Test
    public void testCreateIssue(@Mock Party party, @Mock Identifier identifier) {
        String partyId = "domibus-blue";
        String name = "blue-gw";
        String message = "duplicate identifier";

        //tested method
        partyIdentifierValidator.createIssue(partyId, name, message);
        verify(pModeValidationHelper).createValidationIssue(message, partyId, name);
    }

    @Test
    public void validateForbiddenCharactersInParty(@Mock Party party, @Mock Identifier identifier, @Mock ValidationIssue issue) {
        List<Identifier> identifiers = new ArrayList<>();
        identifiers.add(identifier);
        List<ValidationIssue> issues = new ArrayList<>();
        issues.add(issue);
        when(party.getName()).thenReturn("party3<img src=http://localhost/222/333>");
        when(party.getIdentifiers()).thenReturn(identifiers);
        // a party id type is required for the type name and value checks to run
        when(identifier.getPartyIdType()).thenReturn(new PartyIdType());

        partyIdentifierValidator.validateForbiddenCharactersInParty(issues, party);
        verify(businessProcessValidator, times(4)).validateForbiddenCharacters(eq(issues), nullable(String.class), nullable(String.class));
    }

    @Test
    public void validateDuplicatePartyNameInAllParties(@Mock Party party1,
            @Mock Party party2) {
        List<Party> allParties = new ArrayList<>();
        allParties.add(party1);
        allParties.add(party2);
        when(party1.getName()).thenReturn("blue_gw");
        when(party2.getName()).thenReturn("BLUE_gw");

        partyIdentifierValidator.validateDuplicatePartyNameInAllParties(party1, allParties);
        verify(pModeValidationHelper).createValidationIssue("Duplicate party name [%s] found in parties", "blue_gw");
    }
}
