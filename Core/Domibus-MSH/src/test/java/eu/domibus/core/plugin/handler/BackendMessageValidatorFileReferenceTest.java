package eu.domibus.core.plugin.handler;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.payload.PayloadIdValidator;
import eu.domibus.core.plugin.validation.AttachmentReferenceValidationServiceImpl;
import eu.domibus.ext.services.AttachmentReferenceValidationExtService;
import eu.domibus.plugin.Submission;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PAYLOAD_LIMIT_28ATTACHMENTS_PER_MESSAGE;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BackendMessageValidatorFileReferenceTest {

    @Mock
    private DomibusPropertyProvider domibusPropertyProvider;

    @Spy
    private AttachmentReferenceValidationExtService attachmentReferenceValidationService = new AttachmentReferenceValidationServiceImpl();

    @Mock
    private PayloadIdValidator payloadIdValidator;

    @InjectMocks
    private BackendMessageValidator backendMessageValidator;

    @BeforeEach
    void setUp() {
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PAYLOAD_LIMIT_28ATTACHMENTS_PER_MESSAGE)).thenReturn(false);
    }

    @Test
    void validateSubmissionPayload_shouldRejectFileReferenceWithAuthority() {
        EbMS3Exception exception = assertThrows(
                EbMS3Exception.class,
                () -> backendMessageValidator.validateSubmissionPayload(submissionWithFilepath("file://host/path/to/file.txt"), MSHRole.SENDING)
        );

        assertTrue(exception.getMessage().contains("file:///path/to/file"));
    }

    @Test
    void validateSubmissionPayload_shouldRejectSingleSlashAbsoluteFileReference() {
        EbMS3Exception exception = assertThrows(
                EbMS3Exception.class,
                () -> backendMessageValidator.validateSubmissionPayload(submissionWithFilepath("file:/tmp/payload.txt"), MSHRole.SENDING)
        );

        assertTrue(exception.getMessage().contains("file:///path/to/file"));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void validateSubmissionPayload_shouldAcceptCanonicalFileReference() {
        String filePathToTest = StringUtils.containsIgnoreCase(System.getProperty("os.name"), "win")
                ? "file:///C:/tmp/payload.txt"   // Windows path
                : "file:///tmp/payload.txt";     // Unix/macOS path
        assertDoesNotThrow(
                () -> backendMessageValidator.validateSubmissionPayload(submissionWithFilepath(filePathToTest), MSHRole.SENDING)
        );
    }

    private Submission submissionWithFilepath(String filepath) {
        Submission submission = new Submission();
        Submission.Payload payload = new Submission.Payload("cid:payload", null, Collections.emptyList(), false, null, null);
        payload.setFilepath(filepath);
        submission.addPayload(payload);
        return submission;
    }
}