package eu.domibus.ext.rest;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import eu.domibus.api.pki.MultiDomainCryptoService;

import java.time.LocalDateTime;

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

    protected DomainContextProvider domainContextProvider;
    protected MultiDomainCryptoService multiDomainCryptoService;

    public DssTrustedListsResource(DomainContextProvider domainContextProvider, MultiDomainCryptoService multiDomainCryptoService) {
        this.domainContextProvider = domainContextProvider;
        this.multiDomainCryptoService = multiDomainCryptoService;
    }

    @Operation(summary = "Refresh trusted lists", description = "Download the Trusted Lists and apply needed changes in DSS list of trusted CAs",
            security = @SecurityRequirement(name = "DomibusBasicAuth"))
    @PutMapping(path = "/refresh")
    public void refreshTrustedLists() {
        LOG.info("Executing refresh trusted lists at: [{}]", LocalDateTime.now());
        multiDomainCryptoService.refreshTrustedLists(domainContextProvider.getCurrentDomain());
    }
}
