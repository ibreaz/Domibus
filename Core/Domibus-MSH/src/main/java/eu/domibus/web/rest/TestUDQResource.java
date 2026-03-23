package eu.domibus.web.rest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST resource for testUDQ endpoint.
 */
@RestController
@RequestMapping("/testUDQ")
public class TestUDQResource {

    private static final Logger LOG = LoggerFactory.getLogger(TestUDQResource.class);

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String testUDQ() {
        LOG.info("testUDQ endpoint called.");
        return "testUDQ endpoint called successfully.\n";
    }
}
