package eu.domibus.mock;

import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.nonrepudiation.NonRepudiationChecker;
import eu.domibus.core.message.nonrepudiation.SignatureReference;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.w3c.dom.Node;

import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 3.3
 */
@Service("NonRepudiationCheckerMock")
@Primary
public class NonRepudiationCheckerMock implements NonRepudiationChecker {

    @Override
    public List<SignatureReference> getNonRepudiationDetailsFromSecurityInfoNode(Node securityInfo) throws EbMS3Exception {
        return null;
    }

    @Override
    public boolean compareUnorderedReferenceNodeLists(List<SignatureReference> referencesFromSecurityHeader, List<SignatureReference> referencesFromNonRepudiationInformation) {
        return true;
    }

    @Override
    public List<SignatureReference> getNonRepudiationDetailsFromReceipt(Node nonRepudiationInformation) throws EbMS3Exception {
        return null;
    }
}
