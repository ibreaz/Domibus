package eu.domibus.console;

import org.apache.cxf.jaxws.JaxWsServerFactoryBean;
import jakarta.jws.WebService;
import jakarta.jws.WebMethod;
import jakarta.jws.soap.SOAPBinding;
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

    @WebService
    public interface HelloWorld {
        @WebMethod
        String sayHi(String text);
    }

    @WebService(endpointInterface = "eu.domibus.console.CxfConsoleApp$HelloWorld")
    public static class HelloWorldImpl implements HelloWorld {
        public String sayHi(String text) {
            return "Hello " + text;
        }
    }

    @WebServiceProvider
    @ServiceMode(value = Service.Mode.MESSAGE)
    @BindingType(value = jakarta.xml.ws.soap.SOAPBinding.SOAP12HTTP_BINDING)
    public static class MshProvider implements Provider<SOAPMessage> {
        @Override
        public SOAPMessage invoke(SOAPMessage request) {
            LOG.info("Received MSH message");
            // For now, just return the same message or a simple success response
            return request;
        }
    }

    public static void main(String[] args) {
        LOG.info("Starting CXF Console Application...");
        LOG.info("CXF Version: {}", org.apache.cxf.version.Version.getCompleteVersionString());
        
        try {
            HelloWorldImpl implementor = new HelloWorldImpl();
            JaxWsServerFactoryBean svrFactory = new JaxWsServerFactoryBean();
            svrFactory.setServiceClass(HelloWorld.class);
            svrFactory.setAddress("http://localhost:9000/helloWorld");
            svrFactory.setServiceBean(implementor);
            svrFactory.create();

            // MSH endpoint
            JaxWsServerFactoryBean mshFactory = new JaxWsServerFactoryBean();
            mshFactory.setAddress("http://localhost:9000/msh");
            mshFactory.setServiceBean(new MshProvider());
            mshFactory.getInInterceptors().add(new HeaderLogInterceptor());
            mshFactory.create();

            LOG.info("Server ready...");
            
            // For a simple console app, we'll just wait a bit and then exit or keep running
            LOG.info("CXF Server started at http://localhost:9000/helloWorld?wsdl");
            LOG.info("MSH endpoint started at http://localhost:9000/msh");
            
            // In a real console app, you might wait for user input or just sleep
            Thread.sleep(10*60*1000);
            LOG.info("Exiting after 10 minutes...");
            System.exit(0);

        } catch (Exception e) {
            LOG.error("Error starting CXF server", e);
            System.exit(1);
        }
    }
}
