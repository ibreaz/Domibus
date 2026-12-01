package eu.domibus.webservice.backend;

import eu.domibus.webservice.backend.generated.BackendInterface;
import eu.domibus.webservice.backend.generated.BackendService;
import eu.domibus.webservice.backend.generated.SendSuccess;
import eu.domibus.webservice.backend.generated.SendSuccessFault;
import org.apache.cxf.frontend.ClientProxy;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import javax.sql.DataSource;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class BackendApplicationTest {

    @Test
    void startsStandaloneBackendAndExchangesSoapNotifications() throws Exception {
        SpringApplication application = new SpringApplication(BackendApplication.class);
        application.setRegisterShutdownHook(false);
        try (ConfigurableApplicationContext context = application.run("--server.address=127.0.0.1", "--server.port=0")) {
            assertEquals(0, context.getBeanNamesForType(DataSource.class).length,
                    "The standalone SOAP backend must not require a database");
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            BackendInterface backend = new BackendService(
                    URI.create("http://127.0.0.1:" + port + "/backend?wsdl").toURL()).getBACKENDPORT();
            try {
                SendSuccess success = new SendSuccess();
                success.setMessageID("backend-startup-success");
                assertDoesNotThrow(() -> backend.sendSuccess(success));

                SendSuccess rejected = new SendSuccess();
                rejected.setMessageID("backend-startup-err");
                SendSuccessFault fault = assertThrows(SendSuccessFault.class, () -> backend.sendSuccess(rejected));
                assertEquals("Error for message [backend-startup-err]", fault.getMessage());
                assertEquals("0001", fault.getFaultInfo().getCode());
                assertEquals("ERROR_0001", fault.getFaultInfo().getMessage());
            } finally {
                ClientProxy.getClient(backend).destroy();
            }
        }
    }
}
