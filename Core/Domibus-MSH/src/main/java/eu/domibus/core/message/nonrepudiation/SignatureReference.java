package eu.domibus.core.message.nonrepudiation;

import java.util.Objects;

/**
 * A {@code ds:Reference} as far as non-repudiation is concerned: the URI of a signed message part together with the
 * digest of that part.
 * <p>
 * The signature of a sent message lists one such reference per signed part, and the receipt for that message repeats
 * them in its {@code NonRepudiationInformation}. The two are compared reference by reference: the URI and the digest
 * are kept together, so that a digest cannot be taken for the digest of another part.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class SignatureReference {

    private final String uri;

    private final String digestValue;

    /**
     * @param uri         the value of the {@code URI} attribute of the reference; {@code null} when it has none
     * @param digestValue the content of the {@code ds:DigestValue} of the reference; {@code null} when it has none
     */
    public SignatureReference(String uri, String digestValue) {
        this.uri = uri;
        this.digestValue = digestValue;
    }

    public String getUri() {
        return uri;
    }

    public String getDigestValue() {
        return digestValue;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        final SignatureReference that = (SignatureReference) other;
        return Objects.equals(uri, that.uri) && Objects.equals(digestValue, that.digestValue);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uri, digestValue);
    }

    @Override
    public String toString() {
        return "SignatureReference{uri='" + uri + "', digestValue='" + digestValue + "'}";
    }
}
