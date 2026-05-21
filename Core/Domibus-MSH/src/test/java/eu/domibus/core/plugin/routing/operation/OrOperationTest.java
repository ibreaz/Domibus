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
public class OrOperationTest {

    @InjectMocks
    OrOperation orOperation;

    @Test
    public void testGetResultWithTrueAndFalse() throws Exception {
        orOperation.addIntermediateResult(true);
        orOperation.addIntermediateResult(false);

        assertTrue(orOperation.getResult());
    }

    @Test
    public void testGetResultWithFalseAndTrue() throws Exception {
        orOperation.addIntermediateResult(false);
        orOperation.addIntermediateResult(true);

        assertTrue(orOperation.getResult());
    }

    @Test
    public void testGetResultWithTrueAndTrue() throws Exception {
        orOperation.addIntermediateResult(true);
        orOperation.addIntermediateResult(true);

        assertTrue(orOperation.getResult());
    }

    @Test
    public void testGetResultWithFalseAndFalse() throws Exception {
        orOperation.addIntermediateResult(false);
        orOperation.addIntermediateResult(false);

        assertFalse(orOperation.getResult());
    }

    @Test
    public void testGetResultWithShortCircuit() throws Exception {
        orOperation.addIntermediateResult(true);
        assertTrue(orOperation.canShortCircuitOperation());
        orOperation.addIntermediateResult(false);
        assertTrue(orOperation.canShortCircuitOperation());
        orOperation.addIntermediateResult(true);
        assertTrue(orOperation.getResult());
    }
}
