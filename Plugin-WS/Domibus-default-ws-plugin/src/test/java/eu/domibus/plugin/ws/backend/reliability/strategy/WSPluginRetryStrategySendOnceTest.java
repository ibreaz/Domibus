package eu.domibus.plugin.ws.backend.reliability.strategy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class WSPluginRetryStrategySendOnceTest {
    @InjectMocks
    private WSPluginRetryStrategySendOnce retryStrategySendOnce;

    @Test
    public void calculateNextAttempt_SEND_ONCE() {
        Date nextAttempt = retryStrategySendOnce.calculateNextAttempt(null, 1, 2);
        assertNull(nextAttempt);
    }
}
