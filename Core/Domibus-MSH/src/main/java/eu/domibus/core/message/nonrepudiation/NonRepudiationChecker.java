package eu.domibus.core.message.nonrepudiation;

import eu.domibus.core.ebms3.EbMS3Exception;
import org.w3c.dom.Node;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
public interface NonRepudiationChecker {

    /**
     * Returns the references of the signature of a sent message: the signed parts with their digests.
     *
     * @param securityInfo the {@code ds:SignedInfo} element of the signature of the sent message
     * @return the references of the signature, in document order; never empty
     * @throws EbMS3Exception with error EBMS_0302 when the message has no signature or the signature has no reference
     */
    List<SignatureReference> getNonRepudiationDetailsFromSecurityInfoNode(Node securityInfo) throws EbMS3Exception;

    /**
     * Returns the references that a receipt lists as the proof of what was received.
     *
     * @param nonRepudiationInformation the {@code NonRepudiationInformation} element of the receipt
     * @return the references of the receipt, in document order; never empty
     * @throws EbMS3Exception with error EBMS_0302 when the element is missing or lists no reference
     */
    List<SignatureReference> getNonRepudiationDetailsFromReceipt(Node nonRepudiationInformation) throws EbMS3Exception;

    /**
     * Tells whether a receipt lists exactly the references of the signature of the sent message, in any order. A
     * reference matches only as a whole: the same URI with the same digest.
     *
     * @param referencesFromSecurityHeader            the references of the signature of the sent message
     * @param referencesFromNonRepudiationInformation the references the receipt lists
     * @return {@code true} when the two lists hold the same references
     */
    boolean compareUnorderedReferenceNodeLists(List<SignatureReference> referencesFromSecurityHeader, List<SignatureReference> referencesFromNonRepudiationInformation);
}
