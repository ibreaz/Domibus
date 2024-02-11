package eu.domibus.ext.rest;

import eu.domibus.ext.services.TrustedListExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 *
 * Triggers a refresh of the Trusted Lists in DSS
 *
 * @author Breaz Ionut
 * @since 5.0.8
 */

@RestController
@RequestMapping(value = "/ext/trustedlists")
@Tag(name = "trustedLists", description = "Trusted Lists API")
public class DssTrustedListsResource {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DssTrustedListsResource.class);

    @Autowired
    protected TrustedListExtService trustedListExtService;

    @Operation(summary = "Refresh trusted lists", description = "Download the Trusted Lists and apply needed changes in DSS list of trusted CAs",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PutMapping(path = "/refresh")
    public void refreshTrustedLists() {
        trustedListExtService.refreshTrustedLists();
    }
}
