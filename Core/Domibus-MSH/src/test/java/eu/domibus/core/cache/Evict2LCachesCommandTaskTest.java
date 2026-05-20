package eu.domibus.core.cache;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.cluster.Command;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class Evict2LCachesCommandTaskTest {

    @InjectMocks
    private Evict2LCachesCommandTask evict2LCachesCommandTask;

    @Mock
    protected DomibusLocalCacheService domibusLocalCacheService;

    @Test
    public void canHandle() {
        assertTrue(evict2LCachesCommandTask.canHandle(Command.EVICT_2LC_CACHES));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(evict2LCachesCommandTask.canHandle("anothercommand"));
    }

    @Test
    public void execute() {
        Map<String, String> properties = new HashMap<>();
        evict2LCachesCommandTask.execute(properties);
        verify(domibusLocalCacheService).clear2LCCaches(false);
    }
}
