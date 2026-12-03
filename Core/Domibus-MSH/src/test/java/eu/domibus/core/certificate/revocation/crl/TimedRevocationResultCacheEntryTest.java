package eu.domibus.core.certificate.revocation.crl;

import eu.domibus.test.common.PKIUtil;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509CRL;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Sebastian-Ion TINCU
 * @since 5.2.2
 */
class TimedRevocationResultCacheEntryTest {

    @ParameterizedTest
    @CsvSource(useHeadersInDisplayName = true, textBlock = """   
        # CACHED_VALUE, EXPIRY_DATE,           TEST_DATE,              RESULT,  FAILURE_MESSAGE
          1,                                ,  2026-01-01T10:30:00Z,   false,   Should have not been expired per the custom TTL rule when no expiry date defined
          2,            2026-01-01T10:30:00Z,  2026-01-01T10:28:00Z,   false,   Should have been not expired per the custom TTL rule when expiry date before test date
          3,            2026-01-01T10:30:00Z,  2026-01-01T10:32:00Z,   true,    Should have been expired per the custom TTL rule when expiry date after test date
    """)
    public void isExpiredPerCustomTtlRule(String cachedValue, Instant expiryDate, Instant testDate, boolean result, String failureMessage) {
        TimedRevocationResultCacheEntry sut = new TimedRevocationResultCacheEntry(cachedValue, asDate(expiryDate));
        Assertions.assertEquals(result, sut.isExpiredPerCustomTtlRule(asDate(testDate)), failureMessage);
    }

    @Test
    void serialization_keepsTheCachedCrlAndTheCustomTtlRule() throws Exception {
        // given
        Security.addProvider(new BouncyCastleProvider());
        X509CRL crl = new PKIUtil().createCRL(List.of(BigInteger.TEN));
        Date expiryDate = asDate(Instant.parse("2026-01-01T10:30:00Z"));
        TimedRevocationResultCacheEntry entry = new TimedRevocationResultCacheEntry(new CachedX509CRL(crl), expiryDate);

        // when
        TimedRevocationResultCacheEntry deserialized = (TimedRevocationResultCacheEntry)
                CachedX509CRLTest.deserialize(CachedX509CRLTest.serialize(entry), null);

        // then
        CachedX509CRL cachedCrl = (CachedX509CRL) deserialized.getValue();
        assertArrayEquals(crl.getEncoded(), cachedCrl.getCrl().getEncoded());
        assertFalse(deserialized.isExpiredPerCustomTtlRule(asDate(Instant.parse("2026-01-01T10:28:00Z"))));
        assertTrue(deserialized.isExpiredPerCustomTtlRule(asDate(Instant.parse("2026-01-01T10:32:00Z"))));
    }

    private Date asDate(Instant instant) {
        return Optional.ofNullable(instant)
                .map(Date::from)
                .orElse(null);
    }

}
