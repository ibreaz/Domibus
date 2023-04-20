package eu.domibus.core.spring;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import weblogic.management.Helper;
import weblogic.management.MBeanHome;
import weblogic.management.runtime.ServerRuntimeMBean;

import javax.jms.Queue;
import javax.naming.InitialContext;
import javax.servlet.ServletRequestListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.Set;

public class JndiListener implements ServletRequestListener,PropertyChangeListener {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(JndiListener.class);

    public void init(){
        try {
            MBeanHome mbh = Helper.getAdminMBeanHome("weblogic", "weblogic1", "t3://10.1.0.20:7001");
            Set allMBeans = mbh.getAllMBeans();
            for (Object allMBean : allMBeans) {
                LOG.info("Bean name:",allMBean);
            }
            ServerRuntimeMBean serverRuntimeBean = (ServerRuntimeMBean) mbh.getRuntimeMBean("AdminServer", "ServerRuntime");
            serverRuntimeBean.addPropertyChangeListener(this);
        } catch (Exception e) {
            LOG.error("Error initializing the jndi listener",e);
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
        if ("RUNNING".equals(value) ) {
            try {
                LOG.info("Property change evt",evt.getPropertyName());
                InitialContext ctx = new InitialContext();
                Queue q = (Queue)ctx.lookup("jms/domibus.backend.jms.inQueue");
                MBeanHome mbh = Helper.getAdminMBeanHome("weblogic", "weblogic1", "t3://10.1.0.20:7001");
                ServerRuntimeMBean serverRuntimeBean = (ServerRuntimeMBean) mbh.getRuntimeMBean("AdminServer", "ServerRuntime");
                serverRuntimeBean.removePropertyChangeListener(this);
                LOG.info("Loockup for queue worked",q.getQueueName());
            } catch(Exception e ) {
                LOG.error("Error removing JNDI listener",e);
            }
        }
    }
}
