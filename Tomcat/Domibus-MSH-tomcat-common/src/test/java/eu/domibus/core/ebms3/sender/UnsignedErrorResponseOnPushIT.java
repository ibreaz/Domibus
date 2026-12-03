package eu.domibus.core.ebms3.sender;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import jakarta.xml.ws.soap.SOAPFaultException;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Tests what the sending access point does with an ebMS error that the receiving access point returns, unsigned, on the
 * back channel of a pushed user message.
 * <p>
 * The user message is signed and sent through the real CXF client chain to a stub that plays the receiving access
 * point. An ebMS error does not have to be signed, so it is accepted without WS-Security in both forms:
 * <ul>
 *   <li>returned as a SOAP fault with the {@code eb:Error} in the header, which is how Domibus reports an error, it is
 *       reported as the fault of the receiver;</li>
 *   <li>returned without a SOAP fault, it is read and the error of the receiver is reported.</li>
 * </ul>
 * Either way the sending attempt fails and the message is not acknowledged. Only an error is accepted unsigned: a
 * receipt, or an error carrying something that could be read as a receipt, is rejected when it is not signed.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@WireMockTest
class UnsignedErrorResponseOnPushIT extends AbstractPushToStubbedReceiverIT {

    private static final String FAULT_REASON = "An error occurred while processing your request";

    private static final String ERROR =
            "<eb:Error category=\"CONTENT\" errorCode=\"EBMS:0001\" origin=\"ebMS\" severity=\"failure\" shortDescription=\"ValueNotRecognized\">"
                    + "<eb:Description xml:lang=\"en\">value not recognized</eb:Description>"
                    + "<eb:ErrorDetail>the value was not recognized by the receiver</eb:ErrorDetail>"
                    + "</eb:Error>";

    private static final String UNSIGNED_ERROR_SIGNAL_WITHOUT_SOAP_FAULT = unsignedSignal(ERROR);

    private static final String UNSIGNED_RECEIPT = unsignedSignal("<eb:Receipt><eb:UserMessage/></eb:Receipt>");

    // the receipt is of another namespace: read by local name, it would be taken for the receipt of the signal
    private static final String UNSIGNED_ERROR_SIGNAL_WITH_A_LOOK_ALIKE_RECEIPT =
            unsignedSignal(ERROR + "<other:Receipt xmlns:other=\"urn:other\"><eb:UserMessage/></other:Receipt>");

    /**
     * The receiving access point answers with the error signal in the header and a SOAP fault in the body, without
     * WS-Security, as Domibus does. HTTP status 500 is what CXF returns with a SOAP fault; 200 is accepted as well.
     */
    @ParameterizedTest
    @ValueSource(ints = {500, 200})
    void unsignedErrorReturnedAsASoapFaultIsAcceptedAndReportedAsTheReceiverFault(int httpStatus, WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        pushUserMessage(getAS4Response("soapEnvelope-SignalMessage-error.xml"), httpStatus, wireMockRuntimeInfo);

        EbMS3Exception ebMS3Exception = assertInstanceOf(EbMS3Exception.class, dispatchFailure.get());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0005, ebMS3Exception.getEbMS3ErrorCode(),
                "The unsigned error must be reported as a failure of the receiver, not as a security error");
        SOAPFaultException soapFaultException = assertInstanceOf(SOAPFaultException.class, ebMS3Exception.getCause());
        assertTrue(soapFaultException.getMessage().contains(FAULT_REASON), "Unexpected fault: " + soapFaultException.getMessage());
        assertNull(findWsSecurityException(dispatchFailure.get()), "The unsigned SOAP fault must not be rejected by WS-Security");
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    /**
     * The receiving access point answers with the error signal alone: the SOAP body is empty. The error is read and
     * reported with the code the receiver gave, and the message is not acknowledged.
     */
    @Test
    void unsignedErrorReturnedWithoutASoapFaultIsAcceptedAndTheReceiverErrorIsReported(WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        pushUserMessage(UNSIGNED_ERROR_SIGNAL_WITHOUT_SOAP_FAULT, 200, wireMockRuntimeInfo);

        assertNull(dispatchFailure.get(), "The unsigned error must not be rejected");
        assertNotNull(dispatchResponse.get(), "The response carrying the error must be returned by the dispatch");
        ArgumentCaptor<EbMS3Exception> reportedError = ArgumentCaptor.forClass(EbMS3Exception.class);
        verify(reliabilityChecker).handleEbms3Exception(reportedError.capture(), any());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0001, reportedError.getValue().getEbMS3ErrorCode(), "The error of the receiver must be reported");
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    /**
     * Only an error is accepted without WS-Security. An unsigned receipt, and an unsigned error that carries an element
     * which could be read as a receipt, are rejected by WSS4J, which requires the configured signature of them.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("unsignedResponsesThatAreNotOnlyAnError")
    void unsignedResponseThatIsNotOnlyAnErrorIsRejected(String description, String response, WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        pushUserMessage(response, 200, wireMockRuntimeInfo);

        EbMS3Exception ebMS3Exception = assertInstanceOf(EbMS3Exception.class, dispatchFailure.get());
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, ebMS3Exception.getEbMS3ErrorCode());
        assertNotNull(findWsSecurityException(dispatchFailure.get()), "The rejection is expected to come from WSS4J");
        verify(reliabilityChecker, never()).check(any(), any(), any(), any(), any());
        assertMessageStatus(MessageStatus.WAITING_FOR_RETRY);
    }

    static Stream<Arguments> unsignedResponsesThatAreNotOnlyAnError() {
        return Stream.of(
                Arguments.of("receipt", UNSIGNED_RECEIPT),
                Arguments.of("error with a look-alike receipt", UNSIGNED_ERROR_SIGNAL_WITH_A_LOOK_ALIKE_RECEIPT)
        );
    }

    private WSSecurityException findWsSecurityException(Throwable throwable) {
        int index = ExceptionUtils.indexOfType(throwable, WSSecurityException.class);
        if (index < 0) {
            return null;
        }
        return (WSSecurityException) ExceptionUtils.getThrowableList(throwable).get(index);
    }

    private static String unsignedSignal(String signalContent) {
        return "<env:Envelope xmlns:env=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<env:Header>"
                + "<eb:Messaging xmlns:eb=\"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/\" env:mustUnderstand=\"true\">"
                + "<eb:SignalMessage>"
                + "<eb:MessageInfo><eb:Timestamp>2026-12-01T10:00:00.000Z</eb:Timestamp><eb:MessageId>signal@domibus.eu</eb:MessageId></eb:MessageInfo>"
                + signalContent
                + "</eb:SignalMessage>"
                + "</eb:Messaging>"
                + "</env:Header>"
                + "<env:Body/>"
                + "</env:Envelope>";
    }
}
