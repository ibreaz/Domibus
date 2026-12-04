package eu.domibus.core.message.nonrepudiation;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * Regression test for a detail of security finding F4 at {@link NonRepudiationCheckerImpl}: the references of a receipt
 * are compared with the references of the signature of the sent message as pairs, each URI together with its digest.
 * <p>
 * The URIs and the digests used to be put into one flat list of strings and compared as a bag, so a receipt pairing
 * each URI with the digest of another part was accepted: it did not prove that the digests belong to the parts the
 * sender signed. A reference now matches only as a whole.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class NonRepudiationCheckerF4PairingTest {

    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String NRR_NS = "http://docs.oasis-open.org/ebxml-bp/ebbp-signals-2.0";

    private static final String URI_1 = "#id-messaging";
    private static final String URI_2 = "#id-body";
    private static final String DIGEST_1 = "AAAAdigestForMessaging";
    private static final String DIGEST_2 = "BBBBdigestForBody";

    private final NonRepudiationCheckerImpl nonRepudiationChecker = new NonRepudiationCheckerImpl();

    @Test
    void receiptWithSwappedUriDigestPairing_isRejected() throws Exception {
        // Receipt: URI_1 paired with DIGEST_2, URI_2 paired with DIGEST_1 (pairing swapped)
        String receiptReferences = messagePartNrInformation(URI_1, DIGEST_2) + messagePartNrInformation(URI_2, DIGEST_1);

        Assertions.assertFalse(receiptMatchesTheSentSignature(receiptReferences),
                "F4: a receipt that pairs each reference URI with the digest of another part must be rejected");
    }

    @Test
    void receiptListingTheSameReferencesInAnotherOrder_isAccepted() throws Exception {
        String receiptReferences = messagePartNrInformation(URI_2, DIGEST_2) + messagePartNrInformation(URI_1, DIGEST_1);

        Assertions.assertTrue(receiptMatchesTheSentSignature(receiptReferences),
                "The order of the references does not matter, only each URI with its own digest");
    }

    @Test
    void receiptWithADifferentDigest_isRejected() throws Exception {
        String receiptReferences = messagePartNrInformation(URI_1, DIGEST_1) + messagePartNrInformation(URI_2, "COMPLETELY-DIFFERENT-DIGEST");

        Assertions.assertFalse(receiptMatchesTheSentSignature(receiptReferences));
    }

    /**
     * A reference repeated in the receipt accounts for one reference of the sent message only: it cannot stand for a
     * part the receipt does not list.
     */
    @Test
    void receiptRepeatingOneReferenceInsteadOfListingBoth_isRejected() throws Exception {
        String receiptReferences = messagePartNrInformation(URI_1, DIGEST_1) + messagePartNrInformation(URI_1, DIGEST_1);

        Assertions.assertFalse(receiptMatchesTheSentSignature(receiptReferences));
    }

    /**
     * A reference without a digest is still one reference: it does not shift the digests of the other references.
     */
    @Test
    void receiptReferenceWithoutADigest_isRejected() throws Exception {
        String referenceWithoutDigest = "<ebbp:MessagePartNRInformation><ds:Reference URI=\"" + URI_2 + "\"/></ebbp:MessagePartNRInformation>";
        String receiptReferences = messagePartNrInformation(URI_1, DIGEST_1) + referenceWithoutDigest;

        Assertions.assertFalse(receiptMatchesTheSentSignature(receiptReferences));
    }

    @Test
    void signatureReferencesKeepEachUriWithItsDigest() throws Exception {
        List<SignatureReference> fromRequest = nonRepudiationChecker.getNonRepudiationDetailsFromSecurityInfoNode(sentSignedInfo());

        Assertions.assertEquals(Arrays.asList(new SignatureReference(URI_1, DIGEST_1), new SignatureReference(URI_2, DIGEST_2)), fromRequest);
    }

    /**
     * A sent message without a signature gives a receipt nothing to prove: it is reported as an invalid receipt, not as
     * an internal error.
     */
    @Test
    void sentMessageWithoutASignature_isReportedAsAnInvalidReceipt() {
        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class,
                () -> nonRepudiationChecker.getNonRepudiationDetailsFromSecurityInfoNode(null));

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, exception.getEbMS3ErrorCode());
    }

    /**
     * Compares a receipt listing the given references with the signature of the sent message, which signed
     * {@code URI_1} with {@code DIGEST_1} and {@code URI_2} with {@code DIGEST_2}.
     */
    private boolean receiptMatchesTheSentSignature(String receiptReferences) throws Exception {
        Element nonRepudiationInformation = parse(
                "<ebbp:NonRepudiationInformation xmlns:ebbp=\"" + NRR_NS + "\" xmlns:ds=\"" + DS_NS + "\">"
                        + receiptReferences
                        + "</ebbp:NonRepudiationInformation>");

        List<SignatureReference> fromRequest = nonRepudiationChecker.getNonRepudiationDetailsFromSecurityInfoNode(sentSignedInfo());
        List<SignatureReference> fromReceipt = nonRepudiationChecker.getNonRepudiationDetailsFromReceipt(nonRepudiationInformation);

        return nonRepudiationChecker.compareUnorderedReferenceNodeLists(fromRequest, fromReceipt);
    }

    private Element sentSignedInfo() throws Exception {
        return parse(
                "<ds:SignedInfo xmlns:ds=\"" + DS_NS + "\">"
                        + dsReference(URI_1, DIGEST_1)
                        + dsReference(URI_2, DIGEST_2)
                        + "</ds:SignedInfo>");
    }

    private String dsReference(String uri, String digest) {
        return "<ds:Reference URI=\"" + uri + "\">"
                + "<ds:DigestValue>" + digest + "</ds:DigestValue>"
                + "</ds:Reference>";
    }

    private String messagePartNrInformation(String uri, String digest) {
        return "<ebbp:MessagePartNRInformation>"
                + "<ds:Reference URI=\"" + uri + "\">"
                + "<ds:DigestValue>" + digest + "</ds:DigestValue>"
                + "</ds:Reference>"
                + "</ebbp:MessagePartNRInformation>";
    }

    private Element parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document document = builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        return document.getDocumentElement();
    }
}
