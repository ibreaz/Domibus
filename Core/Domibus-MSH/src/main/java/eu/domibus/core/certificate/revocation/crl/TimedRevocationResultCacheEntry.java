package eu.domibus.core.certificate.revocation.crl;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.Optional;

/**
 *
 * @author Sebastian-Ion TINCU
 * @since 5.2.2
 */
public class TimedRevocationResultCacheEntry implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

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

    @Override
    public String toString() {
        return "TimedRevocationResultCacheEntry{" +
                "value=" + value +
                Optional.ofNullable(expiryDate)
                        .map(customTTL -> ", customTTL=" + customTTL)
                        .orElse("") +
                '}';
    }
}
