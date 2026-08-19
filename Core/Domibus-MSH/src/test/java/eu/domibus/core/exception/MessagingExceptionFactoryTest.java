package eu.domibus.core.exception;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.messaging.PModeMismatchException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit test for {@link MessagingExceptionFactory}.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public class MessagingExceptionFactoryTest {

    @Test
    public void testTransform_EBMS_0001_ValueNotRecognized_ShouldReturnPModeMismatchException() {
        EbMS3Exception ebms3Ex = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0001)
                .message("Value not recognized")
                .build();

        MessagingProcessingException result = MessagingExceptionFactory.transform(ebms3Ex);

        Assertions.assertTrue(result instanceof PModeMismatchException, "EBMS_0001 should map to PModeMismatchException");
    }

    @Test
    public void testTransform_EBMS_0003_ValueInconsistent_ShouldReturnPModeMismatchException() {
        EbMS3Exception ebms3Ex = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0003)
                .message("Sender party could not be found")
                .build();

        MessagingProcessingException result = MessagingExceptionFactory.transform(ebms3Ex);

        Assertions.assertTrue(result instanceof PModeMismatchException, "EBMS_0003 should map to PModeMismatchException");
    }

    @Test
    public void testTransform_EBMS_0010_ProcessingModeMismatch_ShouldReturnPModeMismatchException() {
        EbMS3Exception ebms3Ex = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                .message("Processing mode mismatch")
                .build();

        MessagingProcessingException result = MessagingExceptionFactory.transform(ebms3Ex);

        Assertions.assertTrue(result instanceof PModeMismatchException, "EBMS_0010 should map to PModeMismatchException");
    }

    @Test
    public void testTransform_EBMS_0004_Other_ShouldNotReturnPModeMismatchException() {
        EbMS3Exception ebms3Ex = EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                .message("Generic runtime system error")
                .build();

        MessagingProcessingException result = MessagingExceptionFactory.transform(ebms3Ex);

        Assertions.assertFalse(result instanceof PModeMismatchException, "EBMS_0004 (Other) should NOT map to PModeMismatchException");
        Assertions.assertEquals(MessagingProcessingException.class, result.getClass(), "EBMS_0004 should map to generic MessagingProcessingException");
    }
}
