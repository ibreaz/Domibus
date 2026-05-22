package eu.domibus.common.model.configuration;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class IdentifierTest {

    @InjectMocks
    Identifier identifier;

    @Test
    public void equals() {
        identifier = new Identifier();
        identifier.setPartyId("domibus-blue");


        Identifier identifier1 = new Identifier();
        identifier1.setPartyId("domibus-BLUE");

        Assertions.assertFalse(identifier.equals(null));
        Assertions.assertTrue(identifier.equals(identifier));

        Assertions.assertTrue(identifier.equals(identifier1));
        Assertions.assertTrue(identifier1.equals(identifier));

        identifier.setPartyId(null);
        Assertions.assertFalse(identifier.equals(identifier1));
    }

    @Test
    public void equalsPartyIdType(@Mock PartyIdType partyIdType) {
        identifier = new Identifier();
        identifier.setPartyId("domibus-blue");
        partyIdType.setName("partyTypeUrn");
        identifier.setPartyIdType(partyIdType);


        Identifier identifier1 = new Identifier();
        identifier1.setPartyId("domibus-BLUE");

        Assertions.assertFalse(identifier.equals(identifier1));
    }

}
