package eu.domibus.core.ebms3;

/**
 * @author François Gautier
 * @since 5.0
 *
 * Interface to run a function throwing an {@link EbMS3Exception}
 */
@FunctionalInterface
public interface EbMS3Runnable {

    public abstract void run() throws EbMS3Exception;

}
