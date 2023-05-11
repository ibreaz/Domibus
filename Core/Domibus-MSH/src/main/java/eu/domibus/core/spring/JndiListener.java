package eu.domibus.core.spring;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import weblogic.management.provider.ManagementService;
import weblogic.management.runtime.ServerRuntimeMBean;
import weblogic.security.acl.internal.AuthenticatedSubject;
import weblogic.security.service.PrivilegedActions;

import javax.jms.Queue;
import javax.naming.InitialContext;
import javax.servlet.ServletRequestEvent;
import javax.servlet.ServletRequestListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.security.AccessController;

public class JndiListener implements ServletRequestListener, PropertyChangeListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JndiListener.class);

    public void init() {
        try {
            LOG.info("JndiListenerTest 3");

            ServerRuntimeMBean serverRuntimeBean =
                    ManagementService.getRuntimeAccess((AuthenticatedSubject)
                            AccessController.doPrivileged(PrivilegedActions.getKernelIdentityAction())).getServerRuntime();
            serverRuntimeBean.addPropertyChangeListener(this);

            LOG.info("PropertyChangeListener added");
        } catch (Exception e) {
            LOG.error("Error initializing the jndi listener", e);
        }
    }

    /**
     * This method gets called when a bound property is changed.
     *
     * @param evt A PropertyChangeEvent object describing the event source
     *            and the property that has changed.
     */
    @Override
    public void propertyChange(PropertyChangeEvent evt) {
        if (!"State".equalsIgnoreCase(evt.getPropertyName())) return;

        String value = (String) evt.getNewValue();
        LOG.info("Property change evt - " + evt.getPropertyName() + " : " + value);

        if ("RUNNING".equals(value)) {
            String jndiName = "jms/domibus.backend.jms.inQueue";
            try {
                InitialContext ctx = new InitialContext();
                Queue q = (Queue) ctx.lookup(jndiName);
                LOG.info("Lookup for queue " + jndiName + " worked: " + q.getQueueName());
            } catch (Exception e) {
                LOG.error("Lookup for queue " + jndiName + " failed", e);
            }
            try {
                ServerRuntimeMBean serverRuntimeBean =
                        ManagementService.getRuntimeAccess((AuthenticatedSubject)
                                AccessController.doPrivileged(PrivilegedActions.getKernelIdentityAction())).getServerRuntime();
                serverRuntimeBean.removePropertyChangeListener(this);

                LOG.info("PropertyChangeListener removed");
            } catch (Exception e) {
                LOG.error("Error removing JNDI listener", e);
            }
        }
    }

    @Override
    public void requestInitialized(ServletRequestEvent sre) {
    }

    @Override
    public void requestDestroyed(ServletRequestEvent sre) {
    }

}
