package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.ebms3.sender.interceptor.SetPolicyOutInterceptor;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.api.model.MessageType;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.springframework.stereotype.Service;

/**
 * @author Thomas Dussart
 * @since 3.3
 * In case of a pulled message, the outgoing is a user message with attachements which should
 * received the same processing as the outPut of a push message.
 */
@Service
public class SetPolicyOutInterceptorServer extends SetPolicyOutInterceptor {

    @Override
    public void handleMessage(final SoapMessage message) throws Fault {
        Object messageType = message.getExchange().get(MSHDispatcher.MESSAGE_TYPE_OUT);
        if (MessageType.USER_MESSAGE.equals(messageType)) {
            super.handleMessage(message);
        } else {
            final String pModeKey = (String) message.getContextualProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY);
            final LegConfiguration legConfiguration = pModeProvider.getLegConfiguration(pModeKey);

            Security security = legConfiguration.getSecurity();
            SecurityProfile securityProfile = security.getProfile();
            if (securityProfile == null) {
                securityProfile = SecurityProfile.RSA;
            }

            setSignatureProperties(message, securityProfile, false);
        }
    }
}
