package eu.domibus.api.security;

import java.util.Date;

/**
 * @author Thomas Dussart
 * @since 3.3
 * @deprecated use {@link StoreEntry} instead
 */
@Deprecated
public class TrustStoreEntry extends StoreEntry {

    public TrustStoreEntry() {
        super();
    }

    public TrustStoreEntry(String name, String subject, String issuer, Date validFrom, Date validUntil) {
        super(name, subject, issuer, validFrom, validUntil);
    }
}
