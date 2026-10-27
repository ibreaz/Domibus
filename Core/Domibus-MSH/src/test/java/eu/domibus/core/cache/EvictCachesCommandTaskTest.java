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
public class EvictCachesCommandTaskTest {

    @InjectMocks
    private EvictCachesCommandTask evictCachesCommandTask;

    @Mock
    protected DomibusLocalCacheService domibusLocalCacheService;

    @Test
    public void canHandle() {
        assertTrue(evictCachesCommandTask.canHandle(Command.EVICT_CACHES));
    }

    @Test
    public void canHandleWithDifferentCommand() {
        assertFalse(evictCachesCommandTask.canHandle("anothercommand"));
    }

    @Test
    public void execute() {

        evictCachesCommandTask.execute(new HashMap<>());
        verify(domibusLocalCacheService).clearAllCaches(false);
    }
}
