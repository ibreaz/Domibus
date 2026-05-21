package eu.domibus.core.message.pull;

import com.google.common.collect.Sets;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.message.pull.DomainPullFrequencyHelper.DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_PREFIX;
import static org.mockito.Mockito.when;

/**
 * @author Sebastian-Ion TINCU
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomainPullFrequencyHelperTest {

    @InjectMocks
    private DomainPullFrequencyHelper domainPullFrequencyHelper = new DomainPullFrequencyHelper(new Domain("code", "name"));

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    private String defaultPullFrequency = "13";

    @Test
    public void setMpcNames_DefaultPullFrequency() {

        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE)).thenReturn(defaultPullFrequency);

        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_PREFIX + "defaultMPC")).thenReturn(defaultPullFrequency);

        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_FREQUENCY_RECOVERY_TIME)).thenReturn("10");

        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_FREQUENCY_ERROR_COUNT)).thenReturn("10");

        // WHEN
        domainPullFrequencyHelper.setMpcNames(Sets.newHashSet("defaultMPC"));
        Map<String, MpcPullFrequency> mpcPullFrequencyMap = (Map<String, MpcPullFrequency>) ReflectionTestUtils.getField(domainPullFrequencyHelper, "mpcPullFrequencyMap");
        Assertions.assertTrue(mpcPullFrequencyMap.containsKey("defaultMPC"), "Should have populated the pull frequency map for the default MPC");

        Integer pullFrequency = (Integer) ReflectionTestUtils.getField(mpcPullFrequencyMap.get("defaultMPC"), "maxRequestsPerMpc");
        Assertions.assertEquals(Integer.valueOf(defaultPullFrequency), pullFrequency, "Should have used the correct custom frequency for the default MPC");
    }

    @Test
    public void setMpcNames_CustomPullFrequency() {
        // GIVEN
        final String customPullFrequency = "5";
        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE)).thenReturn(defaultPullFrequency);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC_PREFIX + "defaultMPC")).thenReturn(customPullFrequency);
        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_FREQUENCY_RECOVERY_TIME)).thenReturn("10");
        when(domibusPropertyProvider.getProperty(DOMIBUS_PULL_REQUEST_FREQUENCY_ERROR_COUNT)).thenReturn("10");

        // WHEN
        domainPullFrequencyHelper.setMpcNames(Sets.newHashSet("defaultMPC"));
        Map<String, MpcPullFrequency> mpcPullFrequencyMap = (Map<String, MpcPullFrequency>) ReflectionTestUtils.getField(domainPullFrequencyHelper, "mpcPullFrequencyMap");
        Assertions.assertTrue(mpcPullFrequencyMap.containsKey("defaultMPC"), "Should have populated the pull frequency map for the default MPC");

        Integer pullFrequency = (Integer) ReflectionTestUtils.getField(mpcPullFrequencyMap.get("defaultMPC"), "maxRequestsPerMpc");
        Assertions.assertEquals(Integer.valueOf(customPullFrequency), pullFrequency, "Should have used the correct custom frequency for the default MPC");
    }
}
