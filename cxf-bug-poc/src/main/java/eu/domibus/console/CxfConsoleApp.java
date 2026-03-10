package eu.domibus.console;

import org.apache.cxf.jaxws.JaxWsServerFactoryBean;
import jakarta.xml.ws.BindingType;
import jakarta.xml.ws.Provider;
import jakarta.xml.ws.Service;
import jakarta.xml.ws.ServiceMode;
import jakarta.xml.ws.WebServiceProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.xml.soap.SOAPMessage;

public class CxfConsoleApp {
    private static final Logger LOG = LoggerFactory.getLogger(CxfConsoleApp.class);

    @WebServiceProvider
    @ServiceMode(value = Service.Mode.MESSAGE)
    @BindingType(value = jakarta.xml.ws.soap.SOAPBinding.SOAP12HTTP_BINDING)
    public static class MshProvider implements Provider<SOAPMessage> {
        @Override
        public SOAPMessage invoke(SOAPMessage request) {
            LOG.info("Received MSH message");
            // Just return the same message
            return request;
        }
    }

    public static void main(String[] args) {
        LOG.info("Starting CXF Console Application...");
        LOG.info("CXF Version: {}", org.apache.cxf.version.Version.getCompleteVersionString());
        
        try {
            // MSH endpoint
            String mshEndpointAddress = "http://localhost:9000/msh";
            JaxWsServerFactoryBean mshFactory = new JaxWsServerFactoryBean();
            mshFactory.setAddress(mshEndpointAddress);
            mshFactory.setServiceBean(new MshProvider());
            mshFactory.getInInterceptors().add(new HeaderLogInterceptor());
            mshFactory.create();

            LOG.info("MSH endpoint started at " + mshEndpointAddress);
            
            Thread.sleep(10*60*1000);
            System.exit(0);

        } catch (Exception e) {
            LOG.error("Error starting CXF server", e);
            System.exit(1);
        }
    }
}
