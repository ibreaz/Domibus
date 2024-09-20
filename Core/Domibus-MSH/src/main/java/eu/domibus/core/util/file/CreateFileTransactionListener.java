package eu.domibus.core.util.file;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Transaction Listener to handle rollback situation when creating a file.
 *
 * @author François Gautier
 * @since 5.2
 */
public class CreateFileTransactionListener implements TransactionSynchronization {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(CreateFileTransactionListener.class);

    private final File file;

    public CreateFileTransactionListener(File file) {
        this.file = file;
    }

    @Override
    public void afterCompletion(int status) {
        if (STATUS_COMMITTED != status) {
            if (file.exists()) {
                LOG.trace("Deleting existing file: [{}]", file);
                try {
                    Files.delete(file.toPath());
                } catch (IOException e) {
                    LOG.error("Could not delete File [{}] after failed transaction", file.getPath(), e);
                }
            }
        }
    }
}
