package eu.domibus.core.metrics;

import org.slf4j.LoggerFactory;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.lang.management.ManagementFactory;


public class AsyncAppenderMonitorRegistrar {

    protected static final org.slf4j.Logger LOG = LoggerFactory.getLogger(AsyncAppenderMonitorRegistrar.class);
    private final String serverName = System.getProperty("weblogic.Name", "unknown");

    public void register() {
        LOG.info("Trying to register AsyncAppenderMonitor");
        try {
            MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();

            ObjectName name = new ObjectName(
                    "logback.async:type=AsyncAppenderMonitor,name=ASYNC-FILE,server=" + serverName
            );

            AsyncAppenderMonitor mbean = new AsyncAppenderMonitor("ASYNC-FILE");

            if (!mbs.isRegistered(name)) {
                mbs.registerMBean(mbean, name);

                LOG.info("Registered AsyncAppender MBean: {}", name);
            }

            LOG.info("MBeans containing logback:");
            mbs.queryNames(null, null).forEach(query -> {
                if (query.toString().contains("logback")) {
                    LOG.info("Found registered AsyncAppender MBean: {}", query);
                }
            });
        } catch (Exception e) {
            LOG.error(e.getMessage(), e);
        }
    }
}
