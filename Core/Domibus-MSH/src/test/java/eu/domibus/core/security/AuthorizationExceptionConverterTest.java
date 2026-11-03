package eu.domibus.core.security;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

/**
 * Checks the error a sender gets when the authorization step refuses its message, whichever authorization module is
 * active: this includes the default one, used when no authorization extension is installed.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
class AuthorizationExceptionConverterTest {

    private static final String MESSAGE_ID = "received-message-id";

    private static final String AUTHORIZATION_FAILURE = "authorization failure";

    /**
     * Each kind of failure the authorization step knows gets its own error, which refers to the received message.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("knownFailures")
    void toEbMS3Exception_knownFailure_hasItsOwnError(AuthorizationError authorizationError, ErrorCode.EbMS3ErrorCode expectedErrorCode, String expectedMessage) {
        AuthorizationException failure = new AuthorizationException(authorizationError, null, MESSAGE_ID, AUTHORIZATION_FAILURE, null);

        EbMS3Exception ebMS3Exception = AuthorizationExceptionConverter.toEbMS3Exception(failure);

        Assertions.assertEquals(expectedErrorCode, ebMS3Exception.getEbMS3ErrorCode());
        Assertions.assertEquals(expectedMessage, ebMS3Exception.getMessage());
        Assertions.assertEquals(MESSAGE_ID, ebMS3Exception.getRefToMessageId());
    }

    private static Stream<Arguments> knownFailures() {
        return Stream.of(
                Arguments.of(AuthorizationError.INVALID_FORMAT, ErrorCode.EbMS3ErrorCode.EBMS_0001, AUTHORIZATION_FAILURE),
                Arguments.of(AuthorizationError.AUTHORIZATION_REJECTED, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0001.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_TOKEN_ERROR, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0001.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_CONNECTION_REJECTED, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0002.toString()),
                Arguments.of(AuthorizationError.TECHNICAL_ISSUE, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0003.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_SYSTEM_DOWN, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0004.toString()),
                Arguments.of(AuthorizationError.AUTHORIZATION_MODULE_CONFIGURATION_ISSUE, ErrorCode.EbMS3ErrorCode.EBMS_0004, DomibusAuthorizationError.A0004.toString()));
    }

    /**
     * A failure the authorization step has no specific error for is a technical issue.
     */
    @Test
    void toEbMS3Exception_otherFailure_isATechnicalIssue() {
        EbMS3Exception ebMS3Exception = AuthorizationExceptionConverter.toEbMS3Exception(new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, AUTHORIZATION_FAILURE));

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0004, ebMS3Exception.getEbMS3ErrorCode());
        Assertions.assertEquals(DomibusAuthorizationError.A0003.toString(), ebMS3Exception.getMessage());
    }

    /**
     * Any exception the authorization module throws is reported as a technical issue.
     */
    @Test
    void toEbMS3Exception_unexpectedException_isATechnicalIssue() {
        EbMS3Exception ebMS3Exception = AuthorizationExceptionConverter.toEbMS3Exception(new IllegalStateException(AUTHORIZATION_FAILURE));

        Assertions.assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0004, ebMS3Exception.getEbMS3ErrorCode());
        Assertions.assertEquals(DomibusAuthorizationError.A0003.toString(), ebMS3Exception.getMessage());
    }
}
