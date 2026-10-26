package eu.domibus.api.pki;

import java.util.List;

/**
 * Provides the passwords to try for the private keys of a store that cannot be decrypted with the store password.
 * It is called only when the store cannot be loaded otherwise, the passwords are computed only when needed.
 *
 * @author maierga
 * @since 6.0.0
 */
@FunctionalInterface
public interface PrivateKeyPasswordProvider {

    List<String> getPrivateKeyPasswords();
}
