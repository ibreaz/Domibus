package eu.domibus.ext.delegate.services.shutdown;

import eu.domibus.api.shutdown.ShutdownService;
import eu.domibus.ext.services.DomibusShutdownExtService;
import org.springframework.stereotype.Service;

/**
 * Exposes the core shutdown signal to plugins through the extension API.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class DomibusShutdownServiceDelegate implements DomibusShutdownExtService {

    private final ShutdownService shutdownService;

    public DomibusShutdownServiceDelegate(ShutdownService shutdownService) {
        this.shutdownService = shutdownService;
    }

    @Override
    public boolean isStopping() {
        return shutdownService.isStopping();
    }
}
