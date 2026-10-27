package eu.domibus.ext.services;

import eu.domibus.api.exceptions.RequestValidationException;
import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.StoreEntryDTO;

import java.security.KeyStoreException;
import java.util.List;

/**
 * All operations related to keystore files
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
public interface KeyStoreExtService {

    /**
     * Download the keystore file
     *
     * @return {@code KeyStoreContentInfoDTO}
     */
    KeyStoreContentInfoDTO downloadKeystoreContent();

    /**
     * Returns the current keystore entries
     *
     * @return list of {@code StoreEntryDTO}
     */
    List<StoreEntryDTO> getKeyStoreEntries();

    /**
     * Upload a new version of the keystore file
     *
     * @param contentInfo keystore file content bytes
     */
    void uploadKeystoreFile(KeyStoreContentInfoDTO contentInfo);

    /**
     * Adds the specified entry to the keystore pointed by the parameters.
     *
     * @param certificateFile   the content of the certificate
     * @param password          the keystore password
     * @param alias             the name of the entry
     * @throws KeyStoreException when the destination keystore cannot be loaded or its entries cannot be updated
     */
    void addEntry(byte[] certificateFile, String storeType, String password, String alias);

    /**
     * Removes the specified entry from the keystore by its alias name.
     *
     * <p>In case of a keystore, the entry can be a key-pair or certificate; for a truststore, it is a certificate.</p>
     *
     * @param alias the entry name
     */
    void removeEntry(String alias);

    String getStoreFileExtension();
}
