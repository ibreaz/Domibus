package eu.domibus.ext.services;

import eu.domibus.plugin.Submission;
import eu.domibus.plugin.validation.SubmissionValidationException;

import java.util.Collection;

/**
 * @author Ion Perpegel
 * @since 5.2.1
 */
public interface AttachmentReferenceValidationExtService {

    void validateUniqueAttachmentContentIds(Collection<String> contentIds) throws SubmissionValidationException;

    void validateAttachmentReference(String contentId, String contentRef) throws SubmissionValidationException;

    void validateSubmissionPayloadReferences(Submission submission) throws SubmissionValidationException;
}