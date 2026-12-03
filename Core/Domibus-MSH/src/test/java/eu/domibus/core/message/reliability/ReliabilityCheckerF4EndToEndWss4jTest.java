package eu.domibus.core.message.reliability;

import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3Receipt;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.message.nonrepudiation.NonRepudiationCheckerImpl;
import eu.domibus.core.util.xml.XMLUtilImpl;
import eu.domibus.test.common.PKIUtil;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.engine.WSSecurityEngine;
import org.apache.wss4j.dom.engine.WSSecurityEngineResult;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.handler.WSHandlerResult;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression test for security finding F4, driving the real {@link ReliabilityChecker#check} path - the method whose
 * {@code CheckResult.OK} marks a sent message ACKNOWLEDGED - together with the real WSS4J library for the signature of
 * the receipt.
 * <p>
 * A receipt acknowledges a sent message only when two rules hold, each tested on its own:
 * <ul>
 *   <li>the receipt refers to the sent message: its {@code RefToMessageId} is compared with the id of that message;</li>
 *   <li>the proof is read only from inside the receipt, never from another SOAP header of the response.</li>
 * </ul>
 * The controls show that a genuine receipt for the sent message is accepted, and that a genuine receipt for another
 * message is rejected.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class ReliabilityCheckerF4EndToEndWss4jTest {

    private static final String SOAP_NS = "http://www.w3.org/2003/05/soap-envelope";
    private static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String NRR_NS = "http://docs.oasis-open.org/ebxml-bp/ebbp-signals-2.0";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";
    private static final String C14N_EXCLUSIVE = "http://www.w3.org/2001/10/xml-exc-c14n#";

    private static final String RESPONDER_ALIAS = "responder_gw";
    private static final String KEY_PASSWORD = "test123";
    private static final String RECEIPT_MESSAGING_ID = "receipt-messaging";

    // References of the held, still-unacknowledged message X (what the sender is waiting on).
    private static final String[] HELD_MESSAGE_URIS = {"#x-messaging", "#x-body"};
    private static final String[] HELD_MESSAGE_DIGESTS = {"DIGEST-X-MESSAGING", "DIGEST-X-BODY"};
    // References of the different message Y that the receipt genuinely acknowledges.
    private static final String[] OTHER_MESSAGE_URIS = {"#y-messaging", "#y-body"};
    private static final String[] OTHER_MESSAGE_DIGESTS = {"DIGEST-Y-MESSAGING", "DIGEST-Y-BODY"};

    private static final String HELD_MESSAGE_ID = "x-message-id";
    private static final String OTHER_MESSAGE_ID = "y-message-id";

    private final PKIUtil pkiUtil = new PKIUtil();

    private ReliabilityChecker reliabilityChecker;

    @BeforeAll
    static void registerBouncyCastle() {
        Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        WSSConfig.init();
    }

    @BeforeEach
    void setUp() {
        reliabilityChecker = new ReliabilityChecker();
        // protected fields, set directly (same package)
        reliabilityChecker.nonRepudiationChecker = new NonRepudiationCheckerImpl();
        reliabilityChecker.xmlUtil = new XMLUtilImpl(null);
        // finding the ebMS header of the response uses no collaborator of MessageUtil
        reliabilityChecker.messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);
        reliabilityChecker.domibusDomUtil = new DomibusDomUtil();
    }

    @Test
    void receiptSignatureVerifiesUnderWss4j() throws Exception {
        Crypto crypto = buildCrypto();
        Document receipt = buildSignedReceipt(crypto, OTHER_MESSAGE_URIS, OTHER_MESSAGE_DIGESTS);

        WSHandlerResult result = verify(receipt, crypto);
        boolean messagingProtected = false;
        for (WSSecurityEngineResult engineResult : result.getResults()) {
            Integer action = (Integer) engineResult.get(WSSecurityEngineResult.TAG_ACTION);
            if (action == null || action != WSConstants.SIGN) {
                continue;
            }
            @SuppressWarnings("unchecked")
            List<WSDataRef> dataRefs = (List<WSDataRef>) engineResult.get(WSSecurityEngineResult.TAG_DATA_REF_URIS);
            if (dataRefs == null) {
                continue;
            }
            for (WSDataRef dataRef : dataRefs) {
                Element protectedElement = dataRef.getProtectedElement();
                if (protectedElement != null && "Messaging".equals(protectedElement.getLocalName())) {
                    messagingProtected = true;
                }
            }
        }
        Assertions.assertTrue(messagingProtected, "The receipt is genuinely signed over its eb:Messaging");
    }

    @Test
    void forgedReceiptIsRejectedBecauseItRefersToAnotherMessage() throws Exception {
        Crypto crypto = buildCrypto();
        SOAPMessage sentMessageRequest = buildSentMessageRequest();

        // Signed receipt for the other message Y, with an extra NonRepudiationInformation header block for the held
        // message X.
        Document receipt = buildSignedReceipt(crypto, OTHER_MESSAGE_URIS, OTHER_MESSAGE_DIGESTS);
        prependHeldMessageNonRepudiationInformation(receipt);
        SOAPMessage receiptResponse = toSoapMessage(receipt);

        ResponseResult responseResult = responseResultForReceiptOf(OTHER_MESSAGE_ID);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, sentMessageRequest, receiptResponse, responseResult, nonRepudiationReliability(), receiptMatcher()),
                "F4: a receipt for the other message Y must not be accepted as the proof of delivery of the held message X");
        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0302, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains("it refers to message [" + OTHER_MESSAGE_ID + "] and not to the sent message [" + HELD_MESSAGE_ID + "]"),
                "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * Shows the second rule on its own: were the receipt to name the held message X, the extra header block would still
     * not be read. The proof is the one inside the receipt, which lists the references of Y.
     */
    @Test
    void injectedNonRepudiationInformationIsNotReadAsTheProofOfTheReceipt() throws Exception {
        Crypto crypto = buildCrypto();
        SOAPMessage sentMessageRequest = buildSentMessageRequest();

        Document receipt = buildSignedReceipt(crypto, OTHER_MESSAGE_URIS, OTHER_MESSAGE_DIGESTS);
        prependHeldMessageNonRepudiationInformation(receipt);
        SOAPMessage receiptResponse = toSoapMessage(receipt);

        ResponseResult responseResult = responseResultForReceiptOf(HELD_MESSAGE_ID);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, sentMessageRequest, receiptResponse, responseResult, nonRepudiationReliability(), receiptMatcher()));
        Assertions.assertTrue(exception.getMessage().contains("non repudiation information and request message do not match"),
                "Unexpected rejection reason: " + exception.getMessage());
    }

    /**
     * The proof must come from the signal whose reference was checked. Here the response, genuinely signed, carries two
     * signals: the first, which the response is read from, names the held message X but has no proof; the second
     * carries the proof of X. The proof of another signal is not the proof of the receipt that names X.
     */
    @Test
    void proofCarriedByAnotherSignalThanTheOneNamingTheSentMessageIsRejected() throws Exception {
        Crypto crypto = buildCrypto();
        SOAPMessage sentMessageRequest = buildSentMessageRequest();

        Document response = buildSignedResponseWithTheProofInASecondSignal(crypto, HELD_MESSAGE_URIS, HELD_MESSAGE_DIGESTS);
        SOAPMessage receiptResponse = toSoapMessage(response);

        // what is read from the first signal: a receipt naming the held message X
        ResponseResult responseResult = responseResultForReceiptOf(HELD_MESSAGE_ID);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, sentMessageRequest, receiptResponse, responseResult, nonRepudiationReliability(), receiptMatcher()));
        Assertions.assertTrue(exception.getMessage().contains("Invalid NonRepudiationInformation: No element found"),
                "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void control_genuineReceiptForTheSentMessageIsAccepted() throws Exception {
        Crypto crypto = buildCrypto();
        SOAPMessage sentMessageRequest = buildSentMessageRequest();

        Document receipt = buildSignedReceipt(crypto, HELD_MESSAGE_URIS, HELD_MESSAGE_DIGESTS);
        SOAPMessage receiptResponse = toSoapMessage(receipt);

        ResponseResult responseResult = responseResultForReceiptOf(HELD_MESSAGE_ID);

        ReliabilityChecker.CheckResult result = reliabilityChecker.check(
                HELD_MESSAGE_ID, sentMessageRequest, receiptResponse, responseResult, nonRepudiationReliability(), receiptMatcher());

        assertEquals(ReliabilityChecker.CheckResult.OK, result,
                "Control: the genuine receipt naming the sent message and listing its signed references is accepted");
    }

    @Test
    void control_genuineReceiptForAnotherMessageIsRejected() throws Exception {
        Crypto crypto = buildCrypto();
        SOAPMessage sentMessageRequest = buildSentMessageRequest();

        // The same receipt for Y, without the extra header block.
        Document receipt = buildSignedReceipt(crypto, OTHER_MESSAGE_URIS, OTHER_MESSAGE_DIGESTS);
        SOAPMessage receiptResponse = toSoapMessage(receipt);

        ResponseResult responseResult = responseResultForReceiptOf(OTHER_MESSAGE_ID);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, sentMessageRequest, receiptResponse, responseResult, nonRepudiationReliability(), receiptMatcher()));
        Assertions.assertTrue(exception.getMessage().contains("it refers to message [" + OTHER_MESSAGE_ID + "]"),
                "Control: the genuine receipt for Y is rejected for the held message X, got: " + exception.getMessage());
    }

    // --- sent message (request) --------------------------------------------------------------------------------------

    /**
     * The held message X, as the sender keeps it: a SOAP header carrying its ebMS header with the id of X, and the
     * signature's {@code ds:SignedInfo} with X's reference URIs and digests. {@code ReliabilityChecker} reads these to
     * know which message the receipt must name and what it must prove.
     */
    private SOAPMessage buildSentMessageRequest() throws Exception {
        Document document = newDocument();
        Element envelope = document.createElementNS(SOAP_NS, "soap:Envelope");
        document.appendChild(envelope);
        Element header = document.createElementNS(SOAP_NS, "soap:Header");
        envelope.appendChild(header);

        Element sentMessaging = document.createElementNS(EBMS_NS, "eb:Messaging");
        Element userMessage = document.createElementNS(EBMS_NS, "eb:UserMessage");
        Element messageInfo = document.createElementNS(EBMS_NS, "eb:MessageInfo");
        Element messageId = document.createElementNS(EBMS_NS, "eb:MessageId");
        messageId.setTextContent(HELD_MESSAGE_ID);
        messageInfo.appendChild(messageId);
        userMessage.appendChild(messageInfo);
        sentMessaging.appendChild(userMessage);
        header.appendChild(sentMessaging);

        Element signature = document.createElementNS(DS_NS, "ds:Signature");
        Element signedInfo = document.createElementNS(DS_NS, "ds:SignedInfo");
        for (int i = 0; i < HELD_MESSAGE_URIS.length; i++) {
            signedInfo.appendChild(dsReference(document, HELD_MESSAGE_URIS[i], HELD_MESSAGE_DIGESTS[i]));
        }
        signature.appendChild(signedInfo);
        header.appendChild(signature);
        envelope.appendChild(document.createElementNS(SOAP_NS, "soap:Body"));

        return toSoapMessage(document);
    }

    // --- genuine signed receipt --------------------------------------------------------------------------------------

    /**
     * Builds a receipt genuinely signed by the responder over its {@code eb:Messaging}, listing the given references as
     * its proof.
     */
    private Document buildSignedReceipt(Crypto crypto, String[] referenceUris, String[] referenceDigests) throws Exception {
        Document document = newDocument();
        Element receiptSignal = signalWithReceipt(document, nonRepudiationInformation(document, referenceUris, referenceDigests));
        return signResponse(document, crypto, receiptSignal);
    }

    /**
     * Builds a response genuinely signed by the responder over its {@code eb:Messaging}, which carries two signals. The
     * first is the one the response is read from: its receipt only echoes a user message and has no proof. The second
     * carries a receipt whose proof lists the given references.
     */
    private Document buildSignedResponseWithTheProofInASecondSignal(Crypto crypto, String[] referenceUris, String[] referenceDigests) throws Exception {
        Document document = newDocument();
        Element firstSignal = signalWithReceipt(document, document.createElementNS(EBMS_NS, "eb:UserMessage"));
        Element secondSignal = signalWithReceipt(document, nonRepudiationInformation(document, referenceUris, referenceDigests));
        return signResponse(document, crypto, firstSignal, secondSignal);
    }

    private Element signalWithReceipt(Document document, Element receiptContent) {
        Element signalMessage = document.createElementNS(EBMS_NS, "eb:SignalMessage");
        Element receipt = document.createElementNS(EBMS_NS, "eb:Receipt");
        receipt.appendChild(receiptContent);
        signalMessage.appendChild(receipt);
        return signalMessage;
    }

    /**
     * Puts the signals into the ebMS header of a response and signs that header as the responder.
     */
    private Document signResponse(Document document, Crypto crypto, Element... signalMessages) throws Exception {
        Element envelope = document.createElementNS(SOAP_NS, "soap:Envelope");
        document.appendChild(envelope);
        Element header = document.createElementNS(SOAP_NS, "soap:Header");
        envelope.appendChild(header);

        Element messaging = document.createElementNS(EBMS_NS, "eb:Messaging");
        setWsuId(messaging, RECEIPT_MESSAGING_ID);
        for (Element signalMessage : signalMessages) {
            messaging.appendChild(signalMessage);
        }
        header.appendChild(messaging);

        envelope.appendChild(document.createElementNS(SOAP_NS, "soap:Body"));

        WSSecHeader secHeader = new WSSecHeader(document);
        secHeader.insertSecurityHeader();

        WSSecSignature signature = new WSSecSignature(secHeader);
        signature.setUserInfo(RESPONDER_ALIAS, KEY_PASSWORD);
        signature.setKeyIdentifierType(WSConstants.BST_DIRECT_REFERENCE);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.setSigCanonicalization(C14N_EXCLUSIVE);
        signature.getParts().add(new WSEncryptionPart("Messaging", EBMS_NS, "Element"));

        return signature.build(crypto);
    }

    /**
     * Adds an {@code ebbp:NonRepudiationInformation} listing the references of the held message X as the first child of
     * the SOAP header.
     */
    private void prependHeldMessageNonRepudiationInformation(Document receipt) {
        Element header = (Element) receipt.getElementsByTagNameNS(SOAP_NS, "Header").item(0);
        Element injected = nonRepudiationInformation(receipt, HELD_MESSAGE_URIS, HELD_MESSAGE_DIGESTS);
        header.insertBefore(injected, header.getFirstChild());
    }

    private Element nonRepudiationInformation(Document document, String[] uris, String[] digests) {
        Element nonRepudiationInformation = document.createElementNS(NRR_NS, "ebbp:NonRepudiationInformation");
        for (int i = 0; i < uris.length; i++) {
            Element messagePart = document.createElementNS(NRR_NS, "ebbp:MessagePartNRInformation");
            messagePart.appendChild(dsReference(document, uris[i], digests[i]));
            nonRepudiationInformation.appendChild(messagePart);
        }
        return nonRepudiationInformation;
    }

    private Element dsReference(Document document, String uri, String digest) {
        Element reference = document.createElementNS(DS_NS, "ds:Reference");
        reference.setAttribute("URI", uri);
        Element digestValue = document.createElementNS(DS_NS, "ds:DigestValue");
        digestValue.setTextContent(digest);
        reference.appendChild(digestValue);
        return reference;
    }

    // --- responseResult / reliability / matcher ----------------------------------------------------------------------

    private ResponseResult responseResultForReceiptOf(String refToMessageId) {
        Ebms3Messaging ebms3Messaging = new Ebms3Messaging();
        ebms3Messaging.getOtherAttributes().put(new QName(WSU_NS, "Id"), RECEIPT_MESSAGING_ID);

        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("receipt-signal-id");
        messageInfo.setRefToMessageId(refToMessageId);
        signalMessage.setMessageInfo(messageInfo);

        Ebms3Receipt receipt = new Ebms3Receipt();
        receipt.setAny(Collections.singletonList("<receipt/>"));
        signalMessage.setReceipt(receipt);

        ebms3Messaging.setSignalMessage(signalMessage);

        ResponseResult responseResult = new ResponseResult();
        responseResult.setResponseMessaging(ebms3Messaging);
        return responseResult;
    }

    private Reliability nonRepudiationReliability() {
        Reliability reliability = new Reliability();
        reliability.setNonRepudiation(true);
        return reliability;
    }

    private ReliabilityMatcher receiptMatcher() {
        return new ReliabilityMatcher() {
            @Override
            public boolean matchReliableCallBack(Reliability reliability) {
                return false;
            }

            @Override
            public boolean matchReliableReceipt(Reliability reliability) {
                return true;
            }

            @Override
            public ReliabilityChecker.CheckResult fails() {
                return ReliabilityChecker.CheckResult.ABORT;
            }
        };
    }

    // --- WSS4J / crypto / helpers ------------------------------------------------------------------------------------

    private WSHandlerResult verify(Document document, Crypto crypto) throws Exception {
        WSSecurityEngine engine = new WSSecurityEngine();
        RequestData requestData = new RequestData();
        requestData.setWssConfig(WSSConfig.getNewInstance());
        requestData.setSigVerCrypto(crypto);
        return engine.processSecurityHeader(document, requestData);
    }

    private Crypto buildCrypto() throws Exception {
        KeyPair keyPair = PKIUtil.generateKeyPair();
        X509Certificate certificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(9009), "CN=" + RESPONDER_ALIAS,
                new Date(System.currentTimeMillis() - 86_400_000L),
                new Date(System.currentTimeMillis() + 86_400_000L),
                keyPair);

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(RESPONDER_ALIAS, keyPair.getPrivate(), KEY_PASSWORD.toCharArray(),
                new Certificate[]{certificate});

        Merlin merlin = new Merlin();
        merlin.setKeyStore(keyStore);
        merlin.setTrustStore(keyStore);
        return merlin;
    }

    private SOAPMessage toSoapMessage(Document document) throws Exception {
        MessageFactory messageFactory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        SOAPMessage soapMessage = messageFactory.createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private void setWsuId(Element element, String id) {
        element.setAttributeNS(WSU_NS, "wsu:Id", id);
        element.setIdAttributeNS(WSU_NS, "Id", true);
    }

    private Document newDocument() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.newDocument();
    }
}
