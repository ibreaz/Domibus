package eu.domibus.core.shutdown.plugin;

import eu.domibus.core.shutdown.DomibusShutdownService;
import eu.domibus.ext.services.DomibusShutdownExtService;
import org.springframework.stereotype.Service;

/**
 * Exposes the core shutdown signal to plugins through the extension API.
 *
 * @author Cosmin Baciu
 * @since 5.2.2
 */
@Service
public class DomibusShutdownExtServiceImpl implements DomibusShutdownExtService {

    private final DomibusShutdownService domibusShutdownService;

    public DomibusShutdownExtServiceImpl(DomibusShutdownService domibusShutdownService) {
        this.domibusShutdownService = domibusShutdownService;
    }

    @Override
    public boolean isStopping() {
        return domibusShutdownService.isStopping();
    }
}
