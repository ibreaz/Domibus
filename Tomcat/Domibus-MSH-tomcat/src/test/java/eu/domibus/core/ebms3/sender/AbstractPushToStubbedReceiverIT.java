package eu.domibus.core.ebms3.sender;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MessageStatus;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.common.NotificationType;
import eu.domibus.core.certificate.CertificateValidityPeriodFailureFinder;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.client.DispatchClientProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.reliability.ReliabilityChecker;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.test.common.BackendConnectorMock;
import eu.domibus.test.common.SubmissionUtil;
import javax.xml.soap.SOAPMessage;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.util.AopTestUtils;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import java.util.concurrent.atomic.AtomicReference;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * Base of the tests that push a user message to a stub playing the receiving access point, to see what the sending
 * access point does with the response the stub returns on the back channel.
 * <p>
 * The user message is submitted through the plugin API and pushed, signed, through the real CXF client chain, so that
 * WS-Security really runs on the response. The dispatcher of the test context is a mock; it is made to delegate to a
 * real one. The reliability checker stays the mock of the test context: tests stub or verify it as they need.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
abstract class AbstractPushToStubbedReceiverIT extends AbstractTomcatTestIT {

    protected static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";

    protected static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";

    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";

    private static final String MSH_PATH = "/domibus/services/msh";

    @Autowired
    private SubmissionUtil submissionUtil;

    @Autowired
    private MessageSubmitter messageSubmitter;

    @Autowired
    private MSHDispatcher mshDispatcher;

    @Autowired
    private DispatchClientProvider dispatchClientProvider;

    @Autowired
    private SecurityProfileService securityProfileService;

    @Autowired
    private CertificateValidityPeriodFailureFinder certificateValidityPeriodFailureFinder;

    @Autowired
    protected ReliabilityChecker reliabilityChecker;

    @SuppressWarnings("rawtypes")
    private final BackendConnector backendConnector = Mockito.mock(BackendConnector.class);

    private Object savedJmsManager;

    /** The id of the user message pushed by the test. */
    protected String messageId;

    /** What the dispatch of the user message failed with; empty when it returned a response. */
    protected final AtomicReference<Throwable> dispatchFailure = new AtomicReference<>();

    /** The response the dispatch of the user message returned; empty when it failed. */
    protected final AtomicReference<SOAPMessage> dispatchResponse = new AtomicReference<>();

    @BeforeEach
    void before() {
        when(backendConnectorProvider.getBackendConnector(any(String.class))).thenReturn(backendConnector);
        when(backendConnector.getRequiredNotifications()).thenReturn(NotificationType.DEFAULT_PUSH_NOTIFICATIONS);
        // The test context wraps these mocks in Spring proxies: stub, reset and verify the mocks themselves.
        reliabilityChecker = AopTestUtils.getUltimateTargetObject(reliabilityChecker);
        mshDispatcher = AopTestUtils.getUltimateTargetObject(mshDispatcher);
        Mockito.reset(reliabilityChecker);
        savedJmsManager = itTestsService.modifyJmsManagerToSubmitUserMessage();
    }

    @AfterEach
    void after() {
        Mockito.reset(mshDispatcher);
        Mockito.reset(reliabilityChecker);
        itTestsService.resetBackJmsManager(savedJmsManager);
        itTestsService.deleteAllMessages(messageId);
    }

    /**
     * Submits a user message and lets the real dispatcher push it, signed, to the stub answering with the given
     * response. What the dispatch returned or failed with is recorded.
     */
    protected void pushUserMessage(String response, int httpStatus, WireMockRuntimeInfo wireMockRuntimeInfo) throws Exception {
        stubFor(post(urlEqualTo(MSH_PATH))
                .willReturn(aResponse()
                        .withStatus(httpStatus)
                        .withHeader("Content-Type", "application/soap+xml")
                        .withBody(response)));
        uploadPMode(wireMockRuntimeInfo.getHttpPort());
        dispatchWithTheRealDispatcher();

        Submission submission = submissionUtil.createSubmission();
        messageId = messageSubmitter.submitMessage(submission, BackendConnectorMock.BACKEND_CONNECTOR_NAME).getAs4MessageId();
    }

    protected void assertMessageStatus(MessageStatus expectedMessageStatus) {
        UserMessageLog userMessageLog = itTestsService.findByMessageId(messageId, MSHRole.SENDING);
        assertNotNull(userMessageLog);
        assertEquals(expectedMessageStatus, userMessageLog.getMessageStatus());
    }

    /**
     * The signal of a receipt, to be given as the content of an ebMS header. Its content is not what the tests look at:
     * they look at what the sending access point makes of the signer of the response.
     */
    protected String receipt() {
        return "<eb:SignalMessage>"
                + "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-01T10:00:00.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + UUID.randomUUID() + "@domibus.eu</eb:MessageId>"
                + "<eb:RefToMessageId>sent-message@domibus.eu</eb:RefToMessageId>"
                + "</eb:MessageInfo>"
                + "<eb:Receipt><eb:UserMessage/></eb:Receipt>"
                + "</eb:SignalMessage>";
    }

    /**
     * A SOAP 1.2 envelope whose ebMS header carries a receipt, not signed yet.
     */
    protected String receiptInSoap12Envelope() {
        return "<env:Envelope xmlns:env=\"" + SOAP_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<env:Header>"
                + "<eb:Messaging env:mustUnderstand=\"true\">" + receipt() + "</eb:Messaging>"
                + "</env:Header>"
                + "<env:Body/>"
                + "</env:Envelope>";
    }

    protected Document parse(String envelope) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(envelope.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Adds a {@code wsse:Security} header to the envelope with a signature over the ebMS header and the element with
     * the name of the SOAP 1.2 body, the parts the security profile requires. The certificate of the signer is carried
     * in the header.
     *
     * @param envelope           the SOAP envelope to sign; it is modified
     * @param crypto             the keystore that holds the signing key
     * @param signerAlias        the alias of the signing key in that keystore
     * @param privateKeyPassword the password of the signing key
     */
    protected void sign(Document envelope, Crypto crypto, String signerAlias, String privateKeyPassword) throws Exception {
        WSSecHeader securityHeader = new WSSecHeader(envelope);
        securityHeader.insertSecurityHeader();
        WSSecSignature signature = new WSSecSignature(securityHeader);
        signature.setUserInfo(signerAlias, privateKeyPassword);
        signature.setKeyIdentifierType(WSConstants.BST_DIRECT_REFERENCE);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.getParts().add(new WSEncryptionPart("Messaging", EBMS_NS, "Element"));
        signature.getParts().add(new WSEncryptionPart("Body", SOAP_NS, "Element"));
        signature.build(crypto);
    }

    /**
     * Serializes the envelope as it is: reformatting the signed elements would invalidate the signature.
     */
    protected String serialize(Document envelope) throws Exception {
        Transformer transformer = TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
        StringWriter writer = new StringWriter();
        transformer.transform(new DOMSource(envelope), new StreamResult(writer));
        return writer.toString();
    }

    /**
     * The dispatcher of the test context is a mock: delegates to a real one, so that the CXF client chain and WSS4J
     * really run, and records what the dispatch returned or failed with.
     */
    private void dispatchWithTheRealDispatcher() throws EbMS3Exception {
        MSHDispatcher realDispatcher = new MSHDispatcher();
        ReflectionTestUtils.setField(realDispatcher, "dispatchClientProvider", dispatchClientProvider);
        ReflectionTestUtils.setField(realDispatcher, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(realDispatcher, "domainContextProvider", domainContextProvider);
        ReflectionTestUtils.setField(realDispatcher, "securityProfileService", securityProfileService);
        ReflectionTestUtils.setField(realDispatcher, "certificateValidityPeriodFailureFinder", certificateValidityPeriodFailureFinder);
        doAnswer(invocation -> {
            try {
                SOAPMessage response = realDispatcher.dispatch(
                        invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
                        invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5));
                dispatchResponse.set(response);
                return response;
            } catch (EbMS3Exception | RuntimeException e) {
                dispatchFailure.set(e);
                throw e;
            }
        }).when(mshDispatcher).dispatch(any(), anyString(), anyBoolean(), any(), any(), anyString());
    }
}
