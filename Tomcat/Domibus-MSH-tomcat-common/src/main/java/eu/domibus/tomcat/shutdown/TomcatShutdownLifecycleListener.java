package eu.domibus.tomcat.shutdown;

import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.core.shutdown.DomibusShutdownCoordinator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import jakarta.servlet.ServletContext;
import org.apache.catalina.Context;
import org.apache.catalina.Container;
import org.apache.catalina.Engine;
import org.apache.catalina.Globals;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleEvent;
import org.apache.catalina.LifecycleListener;
import org.apache.catalina.Server;
import org.apache.catalina.Service;
import org.apache.catalina.WebResourceRoot;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import org.springframework.web.context.ServletContextAware;

/**
 * Connects Tomcat's early shutdown events to the Domibus shutdown coordinator.
 * Server or service stop closes admission; only a whole-server stop starts the JVM shutdown watchdog.
 * Service stop waits for the shared grace period and managed resource shutdown before Tomcat pauses
 * connectors, allowing new HTTP requests to receive 503 while accepted requests can finish.
 * Context stop checks the same preparation before Tomcat unloads servlets and filters, and also
 * provides the grace period when only the webapp is stopped.
 * <p>
 * {@link eu.domibus.core.spring.DomibusContextLoaderListener} runs later, after servlet and filter
 * destruction, to close Spring, plugins and finally logging. It cannot provide the earlier HTTP grace period.
 * If preparation fails, this listener rejects context stop and subsequent destruction to keep
 * resources available to unfinished work.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Component
public class TomcatShutdownLifecycleListener implements ServletContextAware, LifecycleListener, DisposableBean {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TomcatShutdownLifecycleListener.class);

    private final DomibusShutdownCoordinator domibusShutdownCoordinator;

    private final TomcatShutdownWatchdog tomcatShutdownWatchdog;

    private Context context;

    private Service service;

    private Server server;

    // Blocks destruction after an unsuccessful stop; false initially allows partial-startup cleanup.
    private volatile boolean shutdownIncomplete;

    public TomcatShutdownLifecycleListener(DomibusShutdownCoordinator domibusShutdownCoordinator,
                                          TomcatShutdownWatchdog tomcatShutdownWatchdog) {
        this.domibusShutdownCoordinator = domibusShutdownCoordinator;
        this.tomcatShutdownWatchdog = tomcatShutdownWatchdog;
    }

    /** Registers early callbacks through Tomcat's public resources attribute. */
    @Override
    public void setServletContext(ServletContext servletContext) {
        Object resources = servletContext.getAttribute(Globals.RESOURCES_ATTR);
        if (!(resources instanceof WebResourceRoot)) {
            String serverInfo = servletContext.getServerInfo();
            if (serverInfo != null && serverInfo.startsWith("Apache Tomcat/")) {
                LOG.warn("Tomcat resources are unavailable; Domibus cannot provide the HTTP grace period before servlet destruction");
            }
            return;
        }
        context = ((WebResourceRoot) resources).getContext();
        // Keep the webapp stop callback even if its owning service or server cannot be found.
        context.addLifecycleListener(this);
        registerContainerShutdownListeners();
    }

    /** Finds the owning service and server so admission closes before their connectors are paused. */
    private void registerContainerShutdownListeners() {
        Container parent = context.getParent();
        while (parent != null && !(parent instanceof Engine)) {
            parent = parent.getParent();
        }
        if (parent == null) {
            LOG.info("Tomcat engine is unavailable; shutdown intake will close at context stop");
            return;
        }
        service = ((Engine) parent).getService();
        if (service == null) {
            LOG.info("Tomcat service is unavailable; shutdown intake will close at context stop");
            return;
        }
        service.addLifecycleListener(this);
        server = service.getServer();
        if (server != null) {
            server.addLifecycleListener(this);
        } else {
            LOG.info("Tomcat server is unavailable; service and context shutdown callbacks are registered, but whole-server timeout diagnostics cannot start");
        }
    }

    /**
     * Starts preparation at server/service stop and protects the context until preparation succeeds.
     * During whole-server shutdown, separate {@code BEFORE_STOP} notifications arrive from the server,
     * service and webapp context. The event source identifies which shutdown stage to handle.
     * The server callback starts preparation without waiting. The service callback waits before connectors
     * pause; the context callback checks the same preparation before servlet destruction. All callbacks
     * share one deadline. Repeated notifications do not create another worker or restart the grace period.
     * <p>
     * Tomcat may also retry stopping the same context after a failed stop, including before destruction.
     * Once this listener rejects a context stop, it continues to reject later stop and destroy attempts.
     */
    @Override
    public void lifecycleEvent(LifecycleEvent event) {
        Lifecycle lifecycle = event.getLifecycle();
        if (Lifecycle.BEFORE_STOP_EVENT.equals(event.getType())) {
            if (lifecycle == server || lifecycle == service) {
                // Server is the whole Tomcat instance; Service owns the connectors and engine hosting this webapp.
                // Both notify us before connectors pause, so admission closes while HTTP requests can still reach us.
                // Server and service events reuse the same preparation worker and deadline.
                domibusShutdownCoordinator.beginShutdown();
                if (lifecycle == server) {
                    // Only a whole-server stop expects JVM exit; observe the deadline initialized by the coordinator.
                    tomcatShutdownWatchdog.start();
                }
                String eventSource = lifecycle == server ? "server" : "service";
                LOG.info("Processing Tomcat lifecycle event [{}] from [{}]: shutdown preparation requested",
                        event.getType(), eventSource);
                if (lifecycle == service) {
                    // Tomcat pauses connectors before stopping contexts. Wait here so fresh connections
                    // reach the shutdown filter throughout the grace period instead of hanging on a paused connector.
                    LOG.info("Waiting for Domibus shutdown preparation before Tomcat pauses its connectors");
                    boolean shutdownPrepared = domibusShutdownCoordinator.prepareShutdownWithinDeadline();
                    if (!shutdownPrepared) {
                        // Let the existing context callback reject unsafe servlet and dependency destruction.
                        LOG.warn("Domibus shutdown preparation is incomplete; the context stop callback will protect unfinished work's dependencies");
                    }
                }
            } else if (lifecycle == context) {
                // Context is this Domibus webapp; it also stops during an application-only stop or reload.
                // Wait before servlet/filter destruction, reusing preparation from an earlier server/service callback.
                if (!shutdownIncomplete) {
                    // Keep destruction blocked even if an unexpected exception escapes preparation.
                    shutdownIncomplete = true;
                    // Close admission before logging, including when only this webapp is stopped.
                    domibusShutdownCoordinator.beginShutdown();
                    LOG.info("Processing Tomcat lifecycle event [{}] from context: waiting for preparation before servlet and filter destruction",
                            event.getType());
                    // Wait while servlets and filters still exist; reuse the coordinator's worker and deadline.
                    boolean shutdownPrepared = domibusShutdownCoordinator.prepareShutdownWithinDeadline();
                    shutdownIncomplete = !shutdownPrepared;
                }
                if (shutdownIncomplete) {
                    LOG.debug("Rejecting Tomcat context stop because Domibus shutdown is incomplete");
                    throw new DomibusCoreException("Domibus managed resource shutdown is incomplete; retaining dependencies until process termination");
                }
                LOG.debug("Domibus shutdown preparation completed; allowing Tomcat to stop the context");
            }
        } else if (lifecycle == context && Lifecycle.BEFORE_DESTROY_EVENT.equals(event.getType()) && shutdownIncomplete) {
            // LifecycleBase.destroy can continue after a failed stop; keep it from
            // releasing the classloader/resources underneath a provider that failed to stop.
            LOG.debug("Rejecting Tomcat context destruction because Domibus shutdown is incomplete");
            throw new DomibusCoreException("Domibus shutdown is incomplete; Tomcat context destruction is unsafe");
        }
    }

    /** Releases Tomcat's references to this application when Spring destroys the bean. */
    @Override
    public void destroy() {
        // Server and service can outlive this webapp; remove their references without stopping the watchdog.
        if (server != null) {
            server.removeLifecycleListener(this);
        }
        if (service != null) {
            service.removeLifecycleListener(this);
        }
        if (context != null) {
            context.removeLifecycleListener(this);
        }
    }
}
