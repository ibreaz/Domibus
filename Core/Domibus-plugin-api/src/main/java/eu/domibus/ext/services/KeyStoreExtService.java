package eu.domibus.ext.services;

import eu.domibus.ext.domain.KeyStoreContentInfoDTO;
import eu.domibus.ext.domain.TrustStoreDTO;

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
     * @return list of {@code TrustStoreDTO}
     */
    List<TrustStoreDTO> getKeyStoreEntries();

    /**
     * Upload a new version of the keystore file
     *
     * @param contentInfo keystore file content bytes
     */
    void uploadKeystoreFile(KeyStoreContentInfoDTO contentInfo);

    /**
     * Adds the specified certificate to the keystore pointed by the parameters
     *
     * @param certificateFile the content of the certificate
     * @param alias           the name of the certificate
     */
    void addCertificate(byte[] certificateFile, String alias);

    /**
     * Removes the specified certificate from the keystore by the alias name
     *
     * @param alias the certificate name
     */
    void removeCertificate(String alias);

    String getStoreFileExtension();
}
