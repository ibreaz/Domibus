package eu.domibus.core.status;

import eu.domibus.core.cxf.DomibusBus;
import org.apache.cxf.ws.policy.PolicyBuilder;
import org.apache.neethi.AssertionBuilderFactory;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusStatusServiceTest {

    @Mock
    private DomibusBus busCore;

    @InjectMocks
    private DomibusStatusService domibusStatusService;

    @Test
    public void testReady(@Mock final org.apache.neethi.PolicyBuilder policyBuilder,
            @Mock final AssertionBuilderFactory assertionBuilderFactory) {
//        when(busCore.getExtension(PolicyBuilder.class)).thenReturn(policyBuilder);
        when(policyBuilder.getAssertionBuilderFactory()).thenReturn(assertionBuilderFactory);
        assertFalse(domibusStatusService.isNotReady());
    }

    @Test
    public void testNotReady(@Mock final org.apache.neethi.PolicyBuilder policyBuilder) {
//        when(busCore.getExtension(PolicyBuilder.class)).thenReturn(policyBuilder);
        when(policyBuilder.getAssertionBuilderFactory()).thenReturn(null);
        assertTrue(domibusStatusService.isNotReady());
    }

}
