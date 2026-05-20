package eu.domibus.core.message.splitandjoin;

import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Splitting;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)

public class SplitAndJoinConfigurationServiceTest {

    @InjectMocks
    SplitAndJoinConfigurationService splitAndJoinConfigurationService;

    @Test
    public void useSplitAndJoin(@Mock LegConfiguration legConfiguration, @Mock Splitting splitting) {

        when(legConfiguration.getSplitting()).thenReturn(splitting);

        Assertions.assertTrue(splitAndJoinConfigurationService.useSplitAndJoin(legConfiguration));
    }

}
