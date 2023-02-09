package eu.domibus.jms.weblogic;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jndi.JndiObjectFactoryBean;

import javax.naming.NamingException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;

import static java.util.concurrent.TimeUnit.SECONDS;

public class RetryJndiObjectFactoryBean extends JndiObjectFactoryBean {

    private static final Logger LOG = LoggerFactory.getLogger(RetryJndiObjectFactoryBean.class);

    private ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(1);

    public void afterPropertiesSet() throws NamingException {
        final ScheduledFuture<?> beeperHandle =
                scheduler.scheduleAtFixedRate(new RetryLookupRunnable(super), 2, 2, SECONDS);
        scheduler.schedule(() -> {
            beeperHandle.cancel(true);
        }, 10, SECONDS);

        try {
            beeperHandle.get();
        } catch (InterruptedException e) {
            LOG.error("Exception with the scheduler.", e);
        } catch (ExecutionException e) {
            LOG.error("Exception with the scheduler.", e);
        }
    }


}

class RetryLookupRunnable implements Runnable {
    private static final Logger LOG = LoggerFactory.getLogger(RetryLookupRunnable.class);
    private final JndiObjectFactoryBean jndiObjectFactoryBean;

    public RetryLookupRunnable(JndiObjectFactoryBean jndiObjectFactoryBean) {
        this.jndiObjectFactoryBean = jndiObjectFactoryBean;
    }

    @Override
    public void run() {
        try {
            jndiObjectFactoryBean.afterPropertiesSet();
        } catch (NamingException e) {
            LOG.error("Error while issuing a JNDI lookup");
        }
    }
}



