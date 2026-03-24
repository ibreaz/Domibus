package eu.domibus.poc.udq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Properties;

/**
 * Resource to trigger the UDQ POC via HTTP.
 */
@RestController
@RequestMapping("/run")
public class UdqPocResource {

    private static final Logger LOG = LoggerFactory.getLogger(UdqPocResource.class);

    private final UdqPocService udqPocService;

    public UdqPocResource(UdqPocService udqPocService) {
        this.udqPocService = udqPocService;
    }

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String runPoc(@RequestParam Map<String, String> params) {
        StringBuilder response = new StringBuilder();
        try {
            Properties config = udqPocService.loadConfig();
            // Allow overriding properties via query parameters
            params.forEach(config::setProperty);

            LOG.info("Triggering UDQ POC from resource...");
            System.out.println("UdqPocResource: Triggering UDQ POC...");
            udqPocService.runPoc(config);

            response.append("UDQ POC triggered successfully.\n");
            response.append("Check the server logs for detailed progress and results.\n");
        } catch (Exception e) {
            LOG.error("Failed to run UDQ POC.", e);
            response.append("ERROR: Failed to run UDQ POC.\n");
            response.append(e.getMessage());
        }
        return response.toString();
    }
}
