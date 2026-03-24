package eu.domibus.web.rest;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST resource for testUDQ endpoint.
 */
@RestController
@RequestMapping("/testUDQ2")
public class TestUDQ2Resource {

    @GetMapping(produces = "text/plain;charset=UTF-8")
    public String testUDQ() {
        return "testUDQ2 endpoint called successfully.\n";
    }
}
