package eu.domibus.jms.weblogic;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jndi.JndiObjectFactoryBean;
import org.springframework.util.Assert;

import javax.naming.NamingException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

public class RetryJndiObjectFactoryBean extends JndiObjectFactoryBean {

    private static final Logger LOG = LoggerFactory.getLogger(RetryJndiObjectFactoryBean.class);

    private ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(1);

    @Override
    protected Object lookup() throws NamingException {
        String jndiName = getJndiName();
        Assert.state(jndiName != null, "No JNDI name specified");
        int count = 0;
        while (count < 10) {
            count++;
            try {
                return lookup(jndiName, getExpectedType());
            }catch (NamingException ne){
                LOG.error("Error while doing a JNDI lookup on:[{}]",jndiName,ne);
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                LOG.error("Error while waiting on the JNDI lookup",e);
            }
        }
        return null;
    }

}





