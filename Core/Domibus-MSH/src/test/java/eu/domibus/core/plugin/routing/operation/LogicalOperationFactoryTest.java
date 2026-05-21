package eu.domibus.core.plugin.routing.operation;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Cosmin Baciu
 * @since 3.2.5
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class LogicalOperationFactoryTest {

    @InjectMocks
    LogicalOperationFactory logicalOperationFactory;


    @Test
    public void testCreateAndOperation() throws Exception {
        final LogicalOperation andOperation = logicalOperationFactory.create(LogicalOperator.AND);
        Assertions.assertTrue(andOperation instanceof AndOperation);
    }

    @Test
    public void testCreateOrOperation() throws Exception {
        final LogicalOperation orOperation = logicalOperationFactory.create(LogicalOperator.OR);
        Assertions.assertTrue(orOperation instanceof OrOperation);
    }
}
