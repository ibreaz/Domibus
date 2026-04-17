package eu.domibus.core.ebms3.receiver.interceptor;

import eu.domibus.core.ebms3.receiver.policy.SetPolicyInClientInterceptor;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.AbstractPhaseInterceptor;
import org.apache.cxf.phase.Phase;
import org.springframework.stereotype.Component;

/**
 * Clears the thread-local raw message XML in the MSH server inbound flow.
 *
 * @author Francois GAUTIER
 * @since 5.2
 */
@Component(value = "clearThreadLocalValuesInterceptor")
public class ClearThreadLocalValuesInterceptor
        extends AbstractPhaseInterceptor<Message> {

    public ClearThreadLocalValuesInterceptor() {
        super(Phase.PRE_INVOKE);
    }

    @Override
    public void handleMessage(Message message) {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
    }

    @Override
    public void handleFault(Message message) {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
    }
}
