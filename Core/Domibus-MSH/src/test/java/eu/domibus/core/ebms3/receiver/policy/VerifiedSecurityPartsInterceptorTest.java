package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.bus.managers.PhaseManagerImpl;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

/**
 * Tests that {@link VerifiedSecurityPartsInterceptor} validates a message with the security profile it was created
 * with, only after WSS4J has run, and rejects the message with a fault when the validation fails.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
public class VerifiedSecurityPartsInterceptorTest {

    @Mock
    private VerifiedSecurityPartsValidator verifiedSecurityPartsValidator;

    private final SecurityProfileConfiguration securityProfileConfiguration = new SecurityProfileConfiguration();

    @Test
    void validatesTheMessageWithTheSecurityProfileItWasCreatedWith() throws Exception {
        VerifiedSecurityPartsInterceptor interceptor = new VerifiedSecurityPartsInterceptor(verifiedSecurityPartsValidator, securityProfileConfiguration);
        SoapMessage message = new SoapMessage(new MessageImpl());

        interceptor.handleMessage(message);

        verify(verifiedSecurityPartsValidator).validateVerifiedParts(eq(message), eq(securityProfileConfiguration), any());
    }

    @Test
    void rejectionIsReportedAsAFaultCarryingTheEbmsError() throws Exception {
        VerifiedSecurityPartsInterceptor interceptor = new VerifiedSecurityPartsInterceptor(verifiedSecurityPartsValidator, securityProfileConfiguration);
        SoapMessage message = new SoapMessage(new MessageImpl());
        EbMS3Exception rejection = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0103)
                .message("Required signature part not signed")
                .build();
        doThrow(rejection).when(verifiedSecurityPartsValidator).validateVerifiedParts(any(), any(), any());

        Fault fault = assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        assertSame(rejection, fault.getCause());
    }

    /**
     * Runs the real CXF chain with a stand-in for WSS4J: the validation runs after WSS4J although the interceptor is
     * added to the chain first, as {@code SetPolicyInServerInterceptor} and {@code SetPolicyInClientInterceptor} may do.
     */
    @Test
    void validationRunsAfterWss4jWhateverTheOrderOfAddition() throws Exception {
        assertValidationRunsAfterWss4j(true);
        assertValidationRunsAfterWss4j(false);
    }

    private void assertValidationRunsAfterWss4j(boolean interceptorAddedFirst) throws Exception {
        final List<String> events = new ArrayList<>();
        // stands in for WSS4JInInterceptor: same id and phase
        AbstractSoapInterceptor wss4jStandIn = new AbstractSoapInterceptor(WSS4JInInterceptor.class.getName(), Phase.PRE_PROTOCOL) {
            @Override
            public void handleMessage(SoapMessage message) throws Fault {
                events.add("wss4j");
            }
        };
        doAnswer(invocation -> events.add("parts validated")).when(verifiedSecurityPartsValidator).validateVerifiedParts(any(), any(), any());
        VerifiedSecurityPartsInterceptor interceptor = new VerifiedSecurityPartsInterceptor(verifiedSecurityPartsValidator, securityProfileConfiguration);

        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setExchange(new ExchangeImpl());
        PhaseInterceptorChain interceptorChain = new PhaseInterceptorChain(new PhaseManagerImpl().getInPhases());
        message.setInterceptorChain(interceptorChain);
        if (interceptorAddedFirst) {
            interceptorChain.add(interceptor);
            interceptorChain.add(wss4jStandIn);
        } else {
            interceptorChain.add(wss4jStandIn);
            interceptorChain.add(interceptor);
        }
        interceptorChain.doIntercept(message);

        assertEquals(Arrays.asList("wss4j", "parts validated"), events,
                "The signed and encrypted parts must be validated only after WSS4J has verified the message");
    }
}
