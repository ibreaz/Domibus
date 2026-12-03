package eu.domibus.core.message.nonrepudiation;

import eu.domibus.api.model.MSHRole;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.List;


/**
 * @author feriaad on 15/02/2016.
 * @author Cosmin Baciu
 */
@Service
public class NonRepudiationCheckerImpl implements NonRepudiationChecker {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(NonRepudiationCheckerImpl.class);
    public static final String REFERENCE = "Reference";
    public static final String MESSAGE_PART_NRINFORMATION = "MessagePartNRInformation";
    public static final String URI = "URI";
    public static final String DIGEST_VALUE = "DigestValue";

    @Override
    public List<SignatureReference> getNonRepudiationDetailsFromSecurityInfoNode(final Node securityInfo) throws EbMS3Exception {
        if (securityInfo == null) {
            // the sent message is not signed, or its signed form is not available: there is nothing a receipt could prove
            LOG.error("The sent message has no SignedInfo node: its signature references cannot be compared with a receipt");
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("No SignedInfo node found in the sent message")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }
        List<SignatureReference> result = new ArrayList<>();

        final NodeList childNodes = securityInfo.getChildNodes();
        if (childNodes == null || childNodes.getLength() == 0) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("No Reference Data found in SignedInfo node")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        for (int i = 0; i < childNodes.getLength(); ++i) {
            final Node item = childNodes.item(i);
            if (REFERENCE.equals(item.getLocalName())) {
                addSignatureReference(item, result);
            }
        }

        if (result.size() == 0) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("No Reference Data found in SignedInfo node")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        return result;
    }

    @Override
    public List<SignatureReference> getNonRepudiationDetailsFromReceipt(Node nonRepudiationInformation) throws EbMS3Exception {

        if (nonRepudiationInformation == null) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("Not found NonRepudiationDetails element.")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        List<SignatureReference> result = new ArrayList<>();
        final NodeList childNodes = nonRepudiationInformation.getChildNodes();
        if (childNodes == null || childNodes.getLength() == 0) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("No Reference Data found in NonRepudiationInformation node")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        for (int i = 0; i < childNodes.getLength(); ++i) {
            final Node item = childNodes.item(i);
            if (MESSAGE_PART_NRINFORMATION.equals(item.getLocalName())) {
                final Node referenceNode = getFirstChild(item, REFERENCE);
                addSignatureReference(referenceNode, result);
            }
        }

        if (result.size() == 0) {
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("No Reference Data found in NonRepudiationInformation node")
                    .mshRole(MSHRole.SENDING)
                    .build();
        }

        return result;
    }

    protected Node getFirstChild(Node parent, String childName) {
        final NodeList childNodes = parent.getChildNodes();
        for (int i = 0; i < childNodes.getLength(); ++i) {
            final Node item = childNodes.item(i);
            if (childName.equals(item.getLocalName())) {
                return item;
            }
        }

        return null;
    }

    protected String getReferenceURI(Node referenceNode) {
        final NamedNodeMap attributes = referenceNode.getAttributes();
        if (attributes == null) {
            return null;
        }
        final Node uri = attributes.getNamedItem(URI);
        if (uri == null) {
            return null;
        }
        return uri.getTextContent();
    }

    protected String getReferenceDigestValue(Node referenceNode) {
        final NodeList childNodes = referenceNode.getChildNodes();

        for (int i = 0; i < childNodes.getLength(); ++i) {
            final Node item = childNodes.item(i);
            if (DIGEST_VALUE.equals(item.getLocalName())) {
                return item.getTextContent();
            }
        }
        return null;
    }

    /**
     * Adds the reference to the result as one entry holding its URI together with its digest. The two are never added
     * separately: a reference that lacks one of them is still one entry, which then matches no complete reference.
     */
    protected void addSignatureReference(Node referenceNode, List<SignatureReference> result) {
        if (referenceNode == null) {
            LOG.warn("Could not add the URI and DigestValue of a reference: referenceNode is null");
            return;
        }

        final String referenceURI = StringUtils.trimToNull(getReferenceURI(referenceNode));
        final String referenceDigestValue = StringUtils.trimToNull(getReferenceDigestValue(referenceNode));
        LOG.debug("Found reference with URI [{}] and DigestValue [{}]", referenceURI, referenceDigestValue);
        final SignatureReference signatureReference = new SignatureReference(referenceURI, referenceDigestValue);
        result.add(signatureReference);
    }

    @Override
    public boolean compareUnorderedReferenceNodeLists(final List<SignatureReference> referencesFromSecurityHeader, final List<SignatureReference> referencesFromNonRepudiationInformation) {
        final int referencesFromSecurityHeaderSize = referencesFromSecurityHeader.size();
        final int referencesFromNonRepudiationInformationSize = referencesFromNonRepudiationInformation.size();
        if (referencesFromSecurityHeaderSize != referencesFromNonRepudiationInformationSize) {
            LOG.debug("References from the Request Security header size [{}] is different than references from the Response Security header [{}]", referencesFromSecurityHeaderSize, referencesFromNonRepudiationInformationSize);
            return false;
        }
        // each reference of the receipt can account for one reference of the request only
        final List<SignatureReference> unmatchedReceiptReferences = new ArrayList<>(referencesFromNonRepudiationInformation);
        for (SignatureReference referenceFromSecurityHeader : referencesFromSecurityHeader) {
            final boolean found = unmatchedReceiptReferences.remove(referenceFromSecurityHeader);
            if (!found) {
                LOG.error("The reference [{}] from the request Signature could not be found, with the same digest, in the response NonRepudiationInformation", referenceFromSecurityHeader);
                return false;
            }
        }

        return true;
    }
}
