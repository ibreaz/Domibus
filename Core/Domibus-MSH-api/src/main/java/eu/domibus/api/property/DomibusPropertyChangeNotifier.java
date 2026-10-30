package eu.domibus.api.property;

import java.util.Map;
import java.util.Set;

/**
 * @author Ion Perpegel
 * @since 4.1.1
 *
 * This notifies the custom action listeners and the other nodes in a cluster environment.
 */
public interface DomibusPropertyChangeNotifier {

    /**
     * Dispatch the property change notification to the interested listeners.
     * @param domainCode the domain on which the property is changed
     * @param propertyName the name of the property whose value has changed
     * @param propertyValue the newly set value
     * @param broadcast whether the other cluster nodes need to be notified
     */
    void signalPropertyValueChanged(String domainCode, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException;

    /**
     * Notifies local listeners for the already persisted children before sending any Add command.
     * A listener rejection prevents cluster emission; separate command sends do not form a
     * distributed transaction.
     *
     * @param domainCode            the target domain, or {@code null} for global/super properties
     * @param propertyValues        concrete child names and their stored values, encrypted where applicable
     * @param propertiesToBroadcast the subset of names requiring cluster notification
     */
    void signalPropertiesAdded(String domainCode, Map<String, String> propertyValues, Set<String> propertiesToBroadcast) throws DomibusPropertyException;

    /**
     * Notifies local listeners after removal and optionally sends a dedicated Delete command.
     *
     * @param domainCode    the target domain, or {@code null} for global/super properties
     * @param propertyName  the removed property
     * @param propertyValue the value visible after removal, possibly a fallback or {@code null}
     * @param broadcast     whether other cluster nodes need to perform the deletion
     */
    void signalPropertyDeleted(String domainCode, String propertyName, String propertyValue, boolean broadcast) throws DomibusPropertyException;

    void addListener(DomibusPropertyChangeListener domibusPropertyChangeListener);
}
