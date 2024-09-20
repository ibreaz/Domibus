package eu.domibus.core.util.file;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Transaction Listener to handle rollback situation when deleting a file.
 *
 * @author François Gautier
 * @since 5.2
 */
public class DeleteFileTransactionListener implements TransactionSynchronization {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DeleteFileTransactionListener.class);

    private final File file;
    private final File saved;

    public DeleteFileTransactionListener(File file, File saved) {
        this.file = file;
        this.saved = saved;
    }

    @Override
    public void afterCompletion(int status) {
        if (STATUS_COMMITTED != status) {
            if (!file.exists()) {
                LOG.trace("Deleting file [{}]", file.getPath());
                try {
                    if (!file.createNewFile()) {
                        LOG.error("Could not create File [{}] after failed transaction", file.getPath());
                    }
                } catch (IOException e) {
                    LOG.error("Could not create File [{}] after failed transaction", file.getPath(), e);
                }
            }
        }
        try {
            LOG.trace("Deleting saved file [{}]", saved.getPath());
            Files.delete(saved.toPath());
        } catch (IOException e) {
            LOG.error("Could not delete saved File [{}] after failed transaction", saved.getPath(), e);
        }
    }
}
