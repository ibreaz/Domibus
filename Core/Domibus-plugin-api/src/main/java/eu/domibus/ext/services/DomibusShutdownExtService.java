package eu.domibus.ext.services;

/**
 * Read-only shutdown signal for plugin background work.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public interface DomibusShutdownExtService {

    /**
     * Plugins should check between independent units of work and finish the current unit before stopping.
     * This signal currently covers coordinated Tomcat shutdown; it remains false on WebLogic and WildFly.
     * A false result does not guarantee that a subsequent message submission will be accepted.
     *
     * @return true when coordinated shutdown has been requested on this node
     */
    boolean isStopping();
}
