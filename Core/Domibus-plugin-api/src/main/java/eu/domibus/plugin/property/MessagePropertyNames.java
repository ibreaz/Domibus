package eu.domibus.plugin.property;

/**
 * Standard message property names used across Domibus Core and Plugins.
 * 
 * @author Ion Perpegel
 * @since 5.2
 */
public interface MessagePropertyNames {
    
    /**
     * Message property name for auto-send control flag.
     * When set to "true", message is automatically submitted when all payloads are ready.
     */
    String AUTO_SEND_IF_COMPLETE = "autoSendIfComplete";
    
    /**
     * String value representing boolean true for message properties.
     */
    String VALUE_TRUE = "true";
}
