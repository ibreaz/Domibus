package eu.domibus.core.certificate.revocation.crl;

import java.io.Serializable;
import java.util.Date;

/**
 *
 * @author Sebastian-Ion TINCU
 * @since 5.2.2
 */
public class TimedRevocationResultCacheEntry implements Serializable {

    private final Object value;

    private Date expiryDate;

    public TimedRevocationResultCacheEntry(Object value, Date expiryDate) {
        this.value = value;
        this.expiryDate = expiryDate;
    }

    public TimedRevocationResultCacheEntry(Object value) {
        this(value, null);
    }

    public Object getValue() {
        return value;
    }

    public boolean isExpiredPerCustomTtlRule(Date date) {
        return expiryDate != null && expiryDate.before(date);
    }
}
