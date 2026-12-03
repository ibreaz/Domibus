package eu.domibus.core.message.reliability;

import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3Receipt;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.sender.ResponseHandler;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.message.nonrepudiation.NonRepudiationCheckerImpl;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.namespace.QName;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import java.io.InputStream;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Regression test for finding F4 at {@link ReliabilityChecker}, on the receipt
 * {@code dataset/as4/security-findings/F4-wrapped-receipt.xml}: the proof of a receipt is read from the single ebMS
 * header of the response, so a response with two {@code eb:Messaging} elements is rejected.
 * <p>
 * The message the receipt is compared with is {@code F4-held-message-request.xml}. The control removes one reference
 * from the security header of the receipt and shows that the early check of {@code check(...)}, which reads the raw
 * security header, then rejects the receipt on its own.
 * <p>
 * Such a receipt received as a response does not normally reach this check: it is rejected after WSS4J by
 * {@code VerifiedSecurityPartsValidator} for the same reason (see {@code VerifiedSecurityPartsValidatorF1F3Test}).
 * {@code ReliabilityChecker} applies the rule on its own as well.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class ReliabilityCheckerF4WrappedReceiptTest {

    private static final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
    private static final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";

    private static final String WRAPPED_RECEIPT_RESOURCE = "dataset/as4/security-findings/F4-wrapped-receipt.xml";
    private static final String HELD_MESSAGE_REQUEST_RESOURCE = "dataset/as4/security-findings/F4-held-message-request.xml";

    /** The id of the held message, as {@code F4-held-message-request.xml} carries it. */
    private static final String HELD_MESSAGE_ID = "x-message-id";

    private static final String FORGED_MESSAGING_ID = "forged-messaging";

    private static final String DECOY_REFERENCE_ID = "REF-decoy";

    private ReliabilityChecker reliabilityChecker;

    @BeforeEach
    void setUp() {
        reliabilityChecker = new ReliabilityChecker();
        // protected fields, set directly (same package)
        reliabilityChecker.nonRepudiationChecker = new NonRepudiationCheckerImpl();
        reliabilityChecker.xmlUtil = new XMLUtilImpl(null);
        reliabilityChecker.pushMatcher = receiptMatcher();
        // finding the ebMS header of the response uses no collaborator of MessageUtil
        reliabilityChecker.messageUtil = new MessageUtil(null, null, null, null, null, null, null, null);
        reliabilityChecker.domibusDomUtil = new DomibusDomUtil();
    }

    @Test
    void wrappedReceiptIsRejectedBecauseTheResponseHasTwoMessagingHeaders() throws Exception {
        SOAPMessage request = sentMessageRequest();
        SOAPMessage wrappedReceipt = loadResponse(true);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, request, wrappedReceipt, responseResultForForgedReceipt(), nonRepudiationReliability()),
                "F4 wrapped form: a receipt with a forged eb:Messaging next to the signed one must be rejected, even though "
                        + "a loose decoy ds:Reference under wsse:Security carries the id of the forged header");

        assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0009, exception.getEbMS3ErrorCode());
        Assertions.assertTrue(exception.getMessage().contains("more than one eb:Messaging"), "Unexpected rejection reason: " + exception.getMessage());
    }

    @Test
    void control_withoutTheDecoyReferenceTheForgedHeaderIsRejectedAsNotSigned() throws Exception {
        SOAPMessage request = sentMessageRequest();
        SOAPMessage wrappedReceiptNoDecoy = loadResponse(false);

        EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class, () ->
                reliabilityChecker.check(HELD_MESSAGE_ID, request, wrappedReceiptNoDecoy, responseResultForForgedReceipt(), nonRepudiationReliability()));

        Assertions.assertTrue(exception.getMessage().contains("eb:Messaging not signed"),
                "Control: with no ds:Reference naming the forged header, the early check rejects it, got: " + exception.getMessage());
    }

    // --- request (sender's held message) -----------------------------------------------------------------------------

    /**
     * The held message as the sender keeps it: a {@code ds:SignedInfo} listing the held message's reference URIs and
     * digests, which {@code ReliabilityChecker} compares the receipt's {@code NonRepudiationInformation} against.
     */
    private SOAPMessage sentMessageRequest() throws Exception {
        return toSoapMessage(loadResource(HELD_MESSAGE_REQUEST_RESOURCE));
    }

    // --- receipt response ------------------------------------------------------------------------------------------------

    /**
     * Loads the receipt from the classpath. With {@code withDecoy} false, one reference is removed from its security
     * header, producing the control case.
     */
    private SOAPMessage loadResponse(boolean withDecoy) throws Exception {
        Document document = loadResource(WRAPPED_RECEIPT_RESOURCE);
        if (!withDecoy) {
            removeDecoyReference(document);
        }
        return toSoapMessage(document);
    }

    private void removeDecoyReference(Document document) {
        NodeList referenceNodes = document.getElementsByTagNameNS(DS_NS, "Reference");
        for (int i = 0; i < referenceNodes.getLength(); i++) {
            Element referenceElement = (Element) referenceNodes.item(i);
            if (DECOY_REFERENCE_ID.equals(referenceElement.getAttribute("Id"))) {
                referenceElement.getParentNode().removeChild(referenceElement);
                return;
            }
        }
        throw new IllegalStateException("Decoy reference " + DECOY_REFERENCE_ID + " not found in envelope " + WRAPPED_RECEIPT_RESOURCE);
    }

    /**
     * The parsed signal metadata the sender holds for the receipt, as {@code ResponseHandler} builds it from the first
     * {@code eb:Messaging}: its {@code wsu:Id}, used by the early check, and a non-empty receipt.
     * {@code ReliabilityChecker} reads the wsu:Id from here, not from the DOM.
     */
    private ResponseResult responseResultForForgedReceipt() {
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId("receipt-signal-id");
        messageInfo.setRefToMessageId(HELD_MESSAGE_ID);

        Ebms3Receipt receipt = new Ebms3Receipt();
        receipt.setAny(Collections.singletonList("<receipt/>"));

        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        signalMessage.setMessageInfo(messageInfo);
        signalMessage.setReceipt(receipt);

        Ebms3Messaging responseMessaging = new Ebms3Messaging();
        responseMessaging.setSignalMessage(signalMessage);
        responseMessaging.getOtherAttributes().put(new QName(WSU_NS, "Id"), FORGED_MESSAGING_ID);

        ResponseResult responseResult = new ResponseResult();
        responseResult.setResponseMessaging(responseMessaging);
        responseResult.setResponseStatus(ResponseHandler.ResponseStatus.OK);
        return responseResult;
    }

    private Reliability nonRepudiationReliability() {
        Reliability reliability = new Reliability();
        reliability.setNonRepudiation(true);
        reliability.setReplyPattern(ReplyPattern.RESPONSE);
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
                return ReliabilityChecker.CheckResult.SEND_FAIL;
            }
        };
    }

    // --- helpers -----------------------------------------------------------------------------------------------------

    private Document loadResource(String resource) throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (inputStream == null) {
                throw new IllegalStateException("Test envelope not found on classpath: " + resource);
            }
            return newDocumentBuilder().parse(inputStream);
        }
    }

    private SOAPMessage toSoapMessage(Document document) throws Exception {
        SOAPMessage soapMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL).createMessage();
        soapMessage.getSOAPPart().setContent(new DOMSource(document));
        soapMessage.saveChanges();
        return soapMessage;
    }

    private DocumentBuilder newDocumentBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder();
    }
}
