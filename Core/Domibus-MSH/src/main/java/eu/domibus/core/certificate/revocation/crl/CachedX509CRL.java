package eu.domibus.core.certificate.revocation.crl;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.security.cert.CRL;
import java.security.cert.CRLException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;
import java.util.Objects;

/**
 * Serializable holder of a {@link X509CRL}, used to keep CRLs in caches that write their entries to off-heap or disk.
 * The CRL is serialized in its DER encoded form and rebuilt with the BouncyCastle provider when read back.
 *
 * @author maierga
 * @since 6.0.0
 */
public class CachedX509CRL implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private transient X509CRL crl;

    public CachedX509CRL(X509CRL crl) {
        this.crl = Objects.requireNonNull(crl, "The CRL to cache must not be null");
    }

    public X509CRL getCrl() {
        return crl;
    }

    @Serial
    private void writeObject(ObjectOutputStream out) throws IOException {
        out.defaultWriteObject();
        byte[] encoded = getEncodedCrl();
        out.writeInt(encoded.length);
        out.write(encoded);
    }

    @Serial
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        crl = decodeCrl(readEncodedCrl(in));
    }

    private byte[] getEncodedCrl() throws IOException {
        try {
            return crl.getEncoded();
        } catch (Exception e) {
            throw new IOException("Could not encode the CRL issued by [" + crl.getIssuerX500Principal() + "]", e);
        }
    }

    private byte[] readEncodedCrl(ObjectInputStream in) throws InvalidObjectException {
        try {
            int length = in.readInt();
            validateEncodedLength(length);
            byte[] encoded = in.readNBytes(length);
            validateNotTruncated(encoded, length);
            return encoded;
        } catch (InvalidObjectException e) {
            throw e;
        } catch (IOException e) {
            throw new InvalidObjectException("Could not read the cached CRL" + ": " + e.getMessage(), e);
        }
    }

    private void validateEncodedLength(int length) throws InvalidObjectException {
        if (length <= 0) {
            throw new InvalidObjectException("Invalid length [" + length + "] of the encoded CRL, expected a positive number of bytes");
        }
    }

    private void validateNotTruncated(byte[] encoded, int length) throws InvalidObjectException {
        if (encoded.length < length) {
            throw new InvalidObjectException("The encoded CRL is truncated: read [" + encoded.length + "] bytes out of [" + length + "]");
        }
    }

    private X509CRL decodeCrl(byte[] encoded) throws InvalidObjectException {
        CRL decoded;
        try {
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509", "BC");
            decoded = certificateFactory.generateCRL(new ByteArrayInputStream(encoded));
        } catch (Exception e) {
            throw new InvalidObjectException("Could not decode the cached CRL" + ": " + e.getMessage(), e);
        }
        if (decoded instanceof X509CRL x509CRL) {
            return x509CRL;
        }
        throw new InvalidObjectException("The cached CRL could not be decoded as a X509 CRL: [" + decoded + "]");
    }

    private int getEncodedLength() {
        try {
            return crl.getEncoded().length;
        } catch (CRLException e) {
            return -1;
        }
    }

    @Override
    public String toString() {
        return "CachedX509CRL{" +
                "issuer=" + crl.getIssuerX500Principal() +
                ", thisUpdate=" + crl.getThisUpdate() +
                ", nextUpdate=" + crl.getNextUpdate() +
                ", encodedLength=" + getEncodedLength() +
                '}';
    }
}
