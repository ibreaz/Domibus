package eu.domibus.ext.delegate.services.trustedList;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.ext.services.TrustedListExtService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 *
 * Service that refreshes the Trusted Lists in DSS
 *
 * @author Breaz Ionut
 * @since 5.0.8
 */

@Service
public class TrustedListServiceDelegate implements TrustedListExtService {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(TrustedListServiceDelegate.class);

    protected DomainContextProvider domainContextProvider;
    protected MultiDomainCryptoService multiDomainCryptoService;

    public TrustedListServiceDelegate(DomainContextProvider domainContextProvider, MultiDomainCryptoService multiDomainCryptoService) {
        this.domainContextProvider = domainContextProvider;
        this.multiDomainCryptoService = multiDomainCryptoService;
    }

    @Override
    public void refreshTrustedLists() {
        LOG.info("Executing refresh trusted lists at: [{}]", LocalDateTime.now());
        multiDomainCryptoService.refreshTrustedLists(domainContextProvider.getCurrentDomain());
    }
}
