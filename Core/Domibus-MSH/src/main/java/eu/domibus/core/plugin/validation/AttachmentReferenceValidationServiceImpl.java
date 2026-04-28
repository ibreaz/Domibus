package eu.domibus.core.plugin.validation;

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

@Service
public class AttachmentReferenceValidationServiceImpl implements AttachmentReferenceValidationExtService {

    private static final String FILE_PROTOCOL = "file";
    private static final String FILE_SCHEME_PREFIX = FILE_PROTOCOL + ":";
    private static final String CANONICAL_FILE_URI_PREFIX = "file:///";

    @Override
    public void validateUniqueAttachmentContentIds(Collection<String> contentIds) throws SubmissionValidationException {
        if (contentIds == null) {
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
        if (StringUtils.isBlank(contentRef) || !StringUtils.startsWithIgnoreCase(contentRef, FILE_SCHEME_PREFIX)) {
            return;
        }

        final URL url;
        try {
            url = new URL(contentRef);
        } catch (MalformedURLException e) {
            throw invalidAttachmentReference(contentId, contentRef, e);
        }

        if (!FILE_PROTOCOL.equalsIgnoreCase(url.getProtocol())) {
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
        if (submission == null || submission.getPayloads() == null) {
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