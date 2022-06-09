package eu.domibus.plugin.webService.rest;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/ext/wsplugin")
public class WSPluginRestResource {

    @GetMapping
    public String getWSPluginTestMessage() {
        return "hello ws plugin";
    }


}
