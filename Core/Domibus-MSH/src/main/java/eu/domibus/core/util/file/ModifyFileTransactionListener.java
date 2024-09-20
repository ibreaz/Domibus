package eu.domibus.core.util.file;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * Transaction Listener to handle rollback situation when modifying a file.
 *
 * @author François Gautier
 * @since 5.2
 */
public class ModifyFileTransactionListener implements TransactionSynchronization {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ModifyFileTransactionListener.class);

    private final File file;
    private final File saved;

    public ModifyFileTransactionListener(File file, File saved) {
        this.file = file;
        this.saved = saved;
    }

    @Override
    public void afterCompletion(int status) {
        if (STATUS_COMMITTED != status) {
            try {
                Files.copy(saved.toPath(), file.toPath(), REPLACE_EXISTING);
            } catch (IOException e) {
                throw new DomibusFileException("could not restore file File " + file.getPath() + " after failed transaction", e);
            }
        } else {
            if (!saved.delete()) {
                LOG.error("Could not delete saved File [{}] after failed transaction", saved.getPath());
            }
        }
    }
}
