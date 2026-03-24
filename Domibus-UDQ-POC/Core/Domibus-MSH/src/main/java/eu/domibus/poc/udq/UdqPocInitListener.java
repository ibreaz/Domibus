package eu.domibus.poc.udq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.ContextLoaderListener;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import javax.servlet.ServletContextEvent;
import java.util.Properties;

/**
 * Listener to initialize the Spring context and print the configuration when the application is started.
 */
public class UdqPocInitListener extends ContextLoaderListener {

    private static final Logger LOG = LoggerFactory.getLogger(UdqPocInitListener.class);

    public UdqPocInitListener(WebApplicationContext context) {
        super(context);
    }

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        super.contextInitialized(sce);

        System.out.println("UdqPocInitListener: Spring context initialized.");
        LOG.info("UdqPocInitListener: Spring context initialized.");

        WebApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(sce.getServletContext());
        UdqPocService udqPocService = context.getBean(UdqPocService.class);
        Properties config = udqPocService.loadConfig();
        udqPocService.logConfig(config);
    }
}
