package eu.domibus.core.plugin.validation;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.ext.services.AttachmentReferenceValidationExtService;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.validation.SubmissionValidationException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Service
public class AttachmentReferenceValidationServiceImpl implements AttachmentReferenceValidationExtService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AttachmentReferenceValidationServiceImpl.class);

    private static final String FILE_PROTOCOL = "file";
    private static final String FILE_SCHEME_PREFIX = FILE_PROTOCOL + ":";
    private static final String CANONICAL_FILE_URI_PREFIX = "file:///";

    @Override
    public void validateUniqueAttachmentContentIds(Collection<String> contentIds) throws SubmissionValidationException {
        if (contentIds == null) {
            LOG.debug("Skipping unique attachment content_id validation because contentIds collection is null");
            return;
        }

        Set<String> seenContentIds = new HashSet<>();
        for (String contentId : contentIds) {
            if (contentId != null && !seenContentIds.add(contentId)) {
                throw new SubmissionValidationException(
                        "Duplicate attachment content_id [" + contentId + "]: each attachment must have a unique content_id");
            }
        }
    }

    @Override
    public void validateAttachmentReference(String contentId, String contentRef) throws SubmissionValidationException {
        if (contentRef == null) {
            LOG.debug("Skipping attachment reference validation for contentId [{}] because contentRef is null", contentId);
            return;
        }

        if (StringUtils.isBlank(contentRef)) {
            throw invalidAttachmentReference(contentId, contentRef, null);
        }

        if (!StringUtils.startsWithIgnoreCase(contentRef, FILE_SCHEME_PREFIX)) {
            LOG.debug("Skipping attachment reference URI validation for contentId [{}] because contentRef [{}] is not a file URI", contentId, contentRef);
            return;
        }

        final URL url;
        try {
            url = new URL(contentRef);
        } catch (MalformedURLException e) {
            throw invalidAttachmentReference(contentId, contentRef, e);
        }

        if (!FILE_PROTOCOL.equalsIgnoreCase(url.getProtocol())) {
            LOG.debug("Skipping attachment reference URI validation for contentId [{}] because protocol [{}] is not [{}]", contentId, url.getProtocol(), FILE_PROTOCOL);
            return;
        }

        if (!StringUtils.startsWithIgnoreCase(contentRef, CANONICAL_FILE_URI_PREFIX)) {
            throw invalidAttachmentReference(contentId, contentRef, null);
        }

        try {
            URI fileUri = url.toURI();
            if (StringUtils.isNotBlank(fileUri.getAuthority())) {
                throw invalidAttachmentReference(contentId, contentRef, null);
            }

            Path filePath = Path.of(fileUri);
            if (!filePath.isAbsolute()) {
                throw invalidAttachmentReference(contentId, contentRef, null);
            }
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw invalidAttachmentReference(contentId, contentRef, e);
        }
    }

    @Override
    public void validateSubmissionPayloadReferences(Submission submission) throws SubmissionValidationException {
        if (submission == null) {
            LOG.debug("Skipping submission payload reference validation because submission is null");
            return;
        }

        if (submission.getPayloads() == null) {
            LOG.debug("Skipping submission payload reference validation because submission payloads are null");
            return;
        }

        for (Submission.Payload payload : submission.getPayloads()) {
            validateAttachmentReference(payload.getContentId(), payload.getFilepath());
        }
    }

    private SubmissionValidationException invalidAttachmentReference(String contentId, String contentRef, Exception cause) {
        String message = String.format(
                "Invalid attachment reference for attachment '%s': '%s'. File URIs must use an absolute local path in the form file:///path/to/file.",
                contentId,
                contentRef
        );
        return cause == null ? new SubmissionValidationException(message) : new SubmissionValidationException(message, cause);
    }
}