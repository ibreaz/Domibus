package eu.domibus.core.ebms3.receiver;

import eu.domibus.api.model.MSHRole;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.certificate.CertificateValidityPeriodFailureFinder;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.pmode.NoMatchingPModeFoundException;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.common.i18n.Message;
import org.apache.cxf.ws.policy.PolicyException;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import jakarta.xml.ws.WebServiceException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import static eu.domibus.common.ErrorCode.EbMS3ErrorCode.*;
import static eu.domibus.core.ebms3.receiver.FaultInHandler.UNKNOWN_ERROR_OCCURRED;
import static org.apache.wss4j.common.ext.WSSecurityException.ErrorCode.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class FaultInHandlerTest {

    public static final String MESSAGE_ID = "123";

    /** What the sender is told when its certificate, or one of its chain, has expired or is not yet valid. */
    private static final String CERTIFICATE_OUTSIDE_ITS_VALIDITY_PERIOD = "The certificate the message is signed with, or a certificate of its chain, has expired or is not yet valid";

    private FaultInHandler faultInHandler = new FaultInHandler();

    /**
     * The handler is built by hand: it is given the real collaborator that reads the failures of WSS4J.
     */
    @BeforeEach
    void setTheCollaboratorThatReadsTheFailuresOfWss4j() {
        ReflectionTestUtils.setField(faultInHandler, "certificateValidityPeriodFailureFinder", new CertificateValidityPeriodFailureFinder());
    }

    @Test
    void testHandleFaultNullContext(){
        Assertions.assertThrows(MissingResourceException. class,() -> faultInHandler.handleFault(null));
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsNoMatchingPModeFoundException(){
        NoMatchingPModeFoundException cause = new NoMatchingPModeFoundException(MESSAGE_ID);

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0010, cause, cause.getMessage()), ebms3Exception);

    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsWebServiceException(){
        String rootCauseMessage = "root cause message";
        Exception rootCause = new Exception(rootCauseMessage);
        WebServiceException cause = new WebServiceException(rootCause);

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0004, rootCause, rootCauseMessage), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsCertificateException(){
        String message = "some message";
        CertificateException cause = new CertificateException(message);

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0101, cause, message), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsWSSecurityExceptionFailedCheck(){
        WSSecurityException cause = new WSSecurityException(FAILED_CHECK);
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0102, cause, cause.getMessage()), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsWSSecurityExceptionFailedAuthentication(){
        WSSecurityException cause = new WSSecurityException(FAILED_AUTHENTICATION);
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0101, cause, cause.getMessage()), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsWSSecurityExceptionOther(){
        WSSecurityException cause = new WSSecurityException(FAILURE);
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0103, cause, cause.getMessage()), ebms3Exception);
    }

    /**
     * WSS4J reports an expired certificate that is itself in the truststore as a failed check, like an invalid
     * signature. The sender is told what is wrong with its certificate, under the error for a signature that could
     * not be validated.
     */
    @Test
    void expiredCertificateThatIsItselfTrustedIsReportedAsFailedAuthentication() {
        WSSecurityException cause = new WSSecurityException(FAILED_CHECK, new CertificateExpiredException("NotAfter: Tue Dec 01 16:41:28 UTC 2026"), "invalidCert");

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0101, cause, CERTIFICATE_OUTSIDE_ITS_VALIDITY_PERIOD), ebms3Exception);
    }

    /**
     * WSS4J reports an expired certificate that is trusted through its issuer as a failed certificate path, which is
     * a general failure for it. The sender gets the same answer as when the certificate itself is trusted.
     */
    @Test
    void expiredCertificateTrustedThroughItsIssuerIsReportedAsFailedAuthentication() {
        CertPathValidatorException certificatePathFailure = new CertPathValidatorException("validity check failed",
                new CertificateExpiredException("NotAfter: Tue Dec 01 16:41:28 UTC 2026"));
        WSSecurityException cause = new WSSecurityException(FAILURE, certificatePathFailure, "certpath", new Object[]{certificatePathFailure.getMessage()});

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0101, cause, CERTIFICATE_OUTSIDE_ITS_VALIDITY_PERIOD), ebms3Exception);
    }

    @Test
    void certificateThatIsNotYetValidIsReportedAsFailedAuthentication() {
        WSSecurityException cause = new WSSecurityException(FAILED_CHECK, new CertificateNotYetValidException("NotBefore: Thu Dec 03 16:41:28 UTC 2026"), "invalidCert");

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0101, cause, CERTIFICATE_OUTSIDE_ITS_VALIDITY_PERIOD), ebms3Exception);
    }

    /**
     * A certificate path that fails for a reason other than the validity period of a certificate keeps the error and
     * the text of WSS4J.
     */
    @Test
    void certificatePathThatFailsForAnotherReasonKeepsTheErrorOfWss4j() {
        CertPathValidatorException certificatePathFailure = new CertPathValidatorException("Path does not chain with any of the trust anchors");
        WSSecurityException cause = new WSSecurityException(FAILURE, certificatePathFailure, "certpath", new Object[]{certificatePathFailure.getMessage()});

        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);

        assertExceptionIsCorrect(new ExpectedFields(EBMS_0103, cause, cause.getMessage()), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenCauseIsUnknownException(){
        Exception cause = new IllegalArgumentException();
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(new Exception(cause), MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0004, cause, UNKNOWN_ERROR_OCCURRED), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenPolicyExceptionWithoutCause(){
        String message = "some message";
        PolicyException exception = new PolicyException(new Message(message, (ResourceBundle) null));
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(exception, MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0103, exception, message), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenSoapFaultWithoutCause(){
        String message = "some message";
        SoapFault exception = new SoapFault(message, new QName(
                XMLConstants.NULL_NS_URI,
                "",
                XMLConstants.DEFAULT_NS_PREFIX));
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(exception, MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0004, exception, message), ebms3Exception);
    }

    @Test
    public void testGetEBMS3ExceptionWhenUnknownExceptionWithoutCause(){
        Exception exception = new IllegalArgumentException();
        EbMS3Exception ebms3Exception = faultInHandler.getEBMS3Exception(exception, MESSAGE_ID);
        assertExceptionIsCorrect(new ExpectedFields(EBMS_0004, null, UNKNOWN_ERROR_OCCURRED), ebms3Exception);
    }

    private static void assertExceptionIsCorrect(ExpectedFields expectedFields, EbMS3Exception ebms3Exception) {
        assertEquals(expectedFields.getErrorCode(), ebms3Exception.getEbMS3ErrorCode(), "Incorrect error code");
        assertEquals(expectedFields.getMessage(), ebms3Exception.getMessage(), "Incorrect message");
        assertEquals(expectedFields.getMessage(), ebms3Exception.getErrorDetail(), "Incorrect error detail");
        assertEquals(MESSAGE_ID, ebms3Exception.getRefToMessageId(), "Incorrect message id");
        assertEquals(expectedFields.getCause(), ebms3Exception.getCause(), "Incorrect exception cause");
        assertEquals(MSHRole.RECEIVING, ebms3Exception.getMshRole(), "Incorrect msh role");
    }

    private static class ExpectedFields {
        private final Exception cause;
        private final ErrorCode.EbMS3ErrorCode errorCode;
        private final String causeMessage;

        public ExpectedFields(ErrorCode.EbMS3ErrorCode errorCode, Exception cause, String causeMessage) {
            this.cause = cause;
            this.errorCode = errorCode;
            this.causeMessage = causeMessage;
        }

        public Exception getCause() {
            return cause;
        }

        public ErrorCode.EbMS3ErrorCode getErrorCode() {
            return errorCode;
        }

        public String getMessage() {
            return causeMessage;
        }
    }
}
