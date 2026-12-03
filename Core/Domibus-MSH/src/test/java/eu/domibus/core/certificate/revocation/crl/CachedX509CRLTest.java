package eu.domibus.core.certificate.revocation.crl;

import eu.domibus.test.common.PKIUtil;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.math.BigInteger;
import java.security.Security;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author maierga
 * @since 6.0.0
 */
class CachedX509CRLTest {

    private static final BigInteger REVOKED_SERIAL = new BigInteger("0400000000011E44A5E404", 16);

    private static final BigInteger NOT_REVOKED_SERIAL = new BigInteger("0400000000011E44A5E499", 16);

    private static final String WILDFLY_DEFAULT_DESERIALIZATION_FILTER = "maxbytes=10485760;maxdepth=128;maxarray=100000;maxrefs=300000";

    private final PKIUtil pkiUtil = new PKIUtil();

    @BeforeAll
    static void addBouncyCastleProvider() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @Test
    void serialization_keepsTheCrlContent() throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));

        // when
        CachedX509CRL deserialized = (CachedX509CRL) deserialize(serialize(new CachedX509CRL(crl)), null);

        // then
        assertArrayEquals(crl.getEncoded(), deserialized.getCrl().getEncoded());
        assertTrue(deserialized.getCrl().isRevoked(certificateWithSerial(REVOKED_SERIAL)));
        assertFalse(deserialized.getCrl().isRevoked(certificateWithSerial(NOT_REVOKED_SERIAL)));
    }

    @Test
    void serialization_keepsTheContentOfACrlLargerThanTheMaxArrayOfTheDeserializationFilter() throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(createSerials(5000));
        assertTrue(crl.getEncoded().length > 100_000, "The CRL should be larger than the maxarray limit of the filter");
        ObjectInputFilter filter = ObjectInputFilter.Config.createFilter(WILDFLY_DEFAULT_DESERIALIZATION_FILTER);

        // when
        CachedX509CRL deserialized = (CachedX509CRL) deserialize(serialize(new CachedX509CRL(crl)), filter);

        // then
        assertArrayEquals(crl.getEncoded(), deserialized.getCrl().getEncoded());
        assertTrue(deserialized.getCrl().isRevoked(certificateWithSerial(BigInteger.valueOf(4321))));
    }

    @Test
    void deserialization_throwsInvalidObjectException_whenTheEncodedCrlIsCorrupted() throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        byte[] serialized = serialize(new CachedX509CRL(crl));
        corruptTheEncodedCrl(serialized, crl.getEncoded());

        // when
        Executable deserialization = () -> deserialize(serialized, null);

        // then
        assertThrows(InvalidObjectException.class, deserialization);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0})
    void deserialization_throwsInvalidObjectException_whenTheLengthOfTheEncodedCrlIsNotPositive(int length) throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        byte[] serialized = serialize(new CachedX509CRL(crl));
        replaceTheLengthOfTheEncodedCrl(serialized, crl.getEncoded(), length);

        // when
        Executable deserialization = () -> deserialize(serialized, null);

        // then
        assertThrows(InvalidObjectException.class, deserialization);
    }

    @Test
    void deserialization_throwsInvalidObjectException_whenTheEncodedCrlIsShorterThanItsLength() throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        byte[] serialized = serialize(new CachedX509CRL(crl));
        replaceTheLengthOfTheEncodedCrl(serialized, crl.getEncoded(), crl.getEncoded().length + 1);

        // when
        Executable deserialization = () -> deserialize(serialized, null);

        // then
        assertThrows(InvalidObjectException.class, deserialization);
    }

    @Test
    void deserialization_throwsInvalidObjectException_whenTheLengthOfTheEncodedCrlIsMaxIntegerAndOnlyAFewBytesFollow() throws Exception {
        // given
        X509CRL crl = pkiUtil.createCRL(List.of(REVOKED_SERIAL));
        byte[] serialized = serialize(new CachedX509CRL(crl));
        replaceTheLengthOfTheEncodedCrl(serialized, crl.getEncoded(), Integer.MAX_VALUE);

        // when
        Executable deserialization = () -> deserialize(serialized, null);

        // then
        assertThrows(InvalidObjectException.class, deserialization);
    }

    private X509Certificate certificateWithSerial(BigInteger serial) throws Exception {
        return pkiUtil.createCertificate(serial, List.of());
    }

    private List<BigInteger> createSerials(int count) {
        return LongStream.rangeClosed(1, count).mapToObj(BigInteger::valueOf).toList();
    }

    private void corruptTheEncodedCrl(byte[] serialized, byte[] encodedCrl) {
        int start = indexOf(serialized, encodedCrl);
        for (int i = start; i < start + 16; i++) {
            serialized[i] = (byte) 0xFF;
        }
    }

    private void replaceTheLengthOfTheEncodedCrl(byte[] serialized, byte[] encodedCrl, int length) {
        int lengthPosition = indexOf(serialized, encodedCrl) - Integer.BYTES;
        serialized[lengthPosition] = (byte) (length >>> 24);
        serialized[lengthPosition + 1] = (byte) (length >>> 16);
        serialized[lengthPosition + 2] = (byte) (length >>> 8);
        serialized[lengthPosition + 3] = (byte) length;
    }

    private int indexOf(byte[] array, byte[] target) {
        for (int i = 0; i <= array.length - target.length; i++) {
            if (Arrays.equals(array, i, i + target.length, target, 0, target.length)) {
                return i;
            }
        }
        throw new IllegalStateException("The encoded CRL was not found in the serialized bytes");
    }

    static byte[] serialize(Serializable object) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(object);
        }
        return bytes.toByteArray();
    }

    static Object deserialize(byte[] serialized, ObjectInputFilter filter) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(serialized))) {
            if (filter != null) {
                in.setObjectInputFilter(filter);
            }
            return in.readObject();
        }
    }
}
