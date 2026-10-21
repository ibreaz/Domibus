package eu.domibus.api.shutdown;

/**
 * Read-only access to the coordinated shutdown state of the current node.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
public interface ShutdownService {

    /**
     * @return true when coordinated shutdown has been requested on this node
     */
    boolean isStopping();
}
