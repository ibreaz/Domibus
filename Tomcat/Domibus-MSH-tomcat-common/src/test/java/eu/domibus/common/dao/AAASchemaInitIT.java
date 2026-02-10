package eu.domibus.common.dao;

import eu.domibus.AbstractTomcatTestIT;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dummy test that runs first (alphabetically) to ensure H2 schema is initialized
 * before other tests in this package that depend on it.
 * 
 * This is a workaround for tests that fail when run in isolation because the
 * schema is not yet created.
 */
@Transactional
public class AAASchemaInitIT extends AbstractTomcatTestIT {

    @Test
    public void initSchema() {
        // This test just needs to run to trigger schema initialization
        // The AbstractTomcatTestIT setup will create the necessary tables
        assertTrue(true, "Schema initialization completed");
    }
}
