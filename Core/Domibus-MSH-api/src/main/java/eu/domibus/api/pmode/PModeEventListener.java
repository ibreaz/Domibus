package eu.domibus.api.pmode;

import java.security.cert.X509Certificate;
import java.util.List;

/**
 * Listens to events triggered by the Pmode management eg refresh pmode, etc
 *
 * @author Cosmin Baciu
 * @since 5.1.1
 */
public interface PModeEventListener {

    default String getName() {
        return this.getClass().getName();
    }

    void onRefreshPMode();


    default void afterDynamicDiscoveryLookup(String finalRecipientValue,
                                     String finalRecipientUrl,
                                     String partyName,
                                     String partyType,
                                     List<String> partyProcessNames,
                                     String certificateCn,
                                     final X509Certificate certificate) {
        // do nothing if not implemented
    }
}
