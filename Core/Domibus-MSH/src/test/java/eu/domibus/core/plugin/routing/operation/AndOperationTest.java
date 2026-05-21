package eu.domibus.core.plugin.routing.operation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Cosmin Baciu
 * @since 3.2.5
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AndOperationTest {

    @InjectMocks
    AndOperation andOperation;

    @Test
    public void testGetResultWithTrueAndFalse() throws Exception {
        andOperation.addIntermediateResult(true);
        andOperation.addIntermediateResult(false);

        assertFalse(andOperation.getResult());
    }

    @Test
    public void testGetResultWithFalseAndTrue() throws Exception {
        andOperation.addIntermediateResult(false);
        andOperation.addIntermediateResult(true);

        assertFalse(andOperation.getResult());
    }

    @Test
    public void testGetResultWithTrueAndTrue() throws Exception {
        andOperation.addIntermediateResult(true);
        andOperation.addIntermediateResult(true);

        assertTrue(andOperation.getResult());
    }

    @Test
    public void testGetResultWithShortCircuit() throws Exception {
        andOperation.addIntermediateResult(true);
        assertFalse(andOperation.canShortCircuitOperation());
        andOperation.addIntermediateResult(false);
        assertTrue(andOperation.canShortCircuitOperation());
        andOperation.addIntermediateResult(true);
        assertFalse(andOperation.getResult());
    }
}
