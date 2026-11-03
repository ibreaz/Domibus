package eu.domibus.core.crypto.spi.model;

import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;

/**
 * Contextual UserMessage information required for trust verification and authorization.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public class UserMessageContext {

    protected UserMessageDTO userMessageDTO;
    protected SecurityProfileDTO securityProfileDTO;
    protected UserMessagePmodeData userMessagePmodeData;

    public UserMessageContext() {
    }

    public UserMessageContext(UserMessageDTO userMessageDTO, SecurityProfileDTO securityProfileDTO,
                              UserMessagePmodeData userMessagePmodeData) {
        this.userMessageDTO = userMessageDTO;
        this.securityProfileDTO = securityProfileDTO;
        this.userMessagePmodeData = userMessagePmodeData;
    }

    public UserMessageDTO getUserMessageDTO() {
        return userMessageDTO;
    }

    public void setUserMessageDTO(UserMessageDTO userMessageDTO) {
        this.userMessageDTO = userMessageDTO;
    }

    public SecurityProfileDTO getSecurityProfileDTO() {
        return securityProfileDTO;
    }

    public void setSecurityProfileDTO(SecurityProfileDTO securityProfileDTO) {
        this.securityProfileDTO = securityProfileDTO;
    }

    public UserMessagePmodeData getUserMessagePmodeData() {
        return userMessagePmodeData;
    }

    public void setUserMessagePmodeData(UserMessagePmodeData userMessagePmodeData) {
        this.userMessagePmodeData = userMessagePmodeData;
    }
}
