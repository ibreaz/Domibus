package eu.domibus.core.message.reliability;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.api.ebms3.model.ObjectFactory;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.Reliability;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.sender.ResponseResult;
import eu.domibus.core.error.ErrorLogService;
import eu.domibus.core.message.nonrepudiation.NonRepudiationChecker;
import eu.domibus.core.message.nonrepudiation.NonRepudiationConstants;
import eu.domibus.core.message.nonrepudiation.SignatureReference;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.DomibusDomUtil;
import eu.domibus.core.util.MessageUtil;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import jakarta.annotation.Resource;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.helpers.DOMUtils;
import org.apache.wss4j.dom.WSConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * @author Christian Koch, Stefan Mueller
 */
@Service
public class ReliabilityChecker {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(ReliabilityChecker.class);

    @Autowired
//    @Qualifier("jaxbContextEBMS")
    @Resource(name = "jaxbContextEBMS")
    protected JAXBContext jaxbContext;

    @Autowired
    protected NonRepudiationChecker nonRepudiationChecker;

    @Autowired
    protected PModeProvider pModeProvider;

    @Autowired
    protected ErrorLogService errorLogService;

    @Autowired
    protected ReliabilityMatcher pushMatcher;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    protected SoapUtil soapUtil;

    @Autowired
    protected XMLUtil xmlUtil;

    @Autowired
    protected MessageUtil messageUtil;

    @Autowired
    protected DomibusDomUtil domibusDomUtil;

    /**
     * Checks the response received for a user message that was pushed.
     *
     * @param sentMessageId  the id of the user message that was sent: the receipt must refer to it
     * @param request        the SOAP message that was sent
     * @param response       the SOAP message carrying the receipt
     * @param responseResult the response as {@code ResponseHandler} read it
     * @param reliability    the reliability the receipt is checked with
     * @return the outcome of the check
     * @throws EbMS3Exception when the receipt is missing or is not a valid receipt for the sent message
     */
    @Transactional(rollbackFor = EbMS3Exception.class)
    public CheckResult check(final String sentMessageId, final SOAPMessage request, final SOAPMessage response, final ResponseResult responseResult, final Reliability reliability) throws EbMS3Exception {
        return checkReliability(sentMessageId, request, response, responseResult, reliability, pushMatcher);
    }

    /**
     * Checks the receipt received for a user message, with the matcher of the way the message was exchanged.
     *
     * @param sentMessageId  the id of the user message that was sent: the receipt must refer to it
     * @param request        the SOAP message that was sent
     * @param response       the SOAP message carrying the receipt
     * @param responseResult the response as {@code ResponseHandler} read it
     * @param reliability    the reliability the receipt is checked with
     * @param matcher        tells what the reliability expects and what a failed check amounts to
     * @return the outcome of the check
     * @throws EbMS3Exception when the receipt is missing or is not a valid receipt for the sent message
     */
    public CheckResult check(final String sentMessageId, final SOAPMessage request, final SOAPMessage response, final ResponseResult responseResult, final Reliability reliability, final ReliabilityMatcher matcher) throws EbMS3Exception {
        return checkReliability(sentMessageId, request, response, responseResult, reliability, matcher);
    }

    protected CheckResult checkReliability(final String sentMessageId, final SOAPMessage request, final SOAPMessage response, final ResponseResult responseResult, final Reliability reliability, final ReliabilityMatcher matcher) throws EbMS3Exception {
        String messageId = null;

        if (matcher.matchReliableCallBack(reliability)) {
            LOG.debug("Reply pattern is waiting for callback, setting message status to WAITING_FOR_CALLBACK.");
            return CheckResult.WAITING_FOR_CALLBACK;
        }

        if (matcher.matchReliableReceipt(reliability)) {
            LOG.debug("Checking reliability for outgoing message");
            if (responseResult.getResponseMessaging() == null ||
                    responseResult.getResponseMessaging().getSignalMessage() == null ||
                    responseResult.getResponseMessaging().getSignalMessage().getReceipt() == null) {

                LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_RECEIPT_INVALID_EMPTY, messageId);
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0301)
                        .message("Receipt is missing")
                        .refToMessageId(messageId)
                        .mshRole(MSHRole.SENDING)
                        .signalMessageId(messageId)
                        .build();
            }

            final Ebms3Messaging ebms3Messaging = responseResult.getResponseMessaging();
            final Ebms3SignalMessage ebms3SignalMessage = ebms3Messaging.getSignalMessage();

            //ReceptionAwareness or NRR found but not expected? report if configuration=true //TODO: make configurable in domibus.properties

            //SignalMessage with Receipt expected
            messageId = getMessageId(ebms3SignalMessage);
            validateReceiptRefersToSentMessage(sentMessageId, ebms3SignalMessage, messageId);
            if (ebms3SignalMessage.getReceipt() != null && ebms3SignalMessage.getReceipt().getAny().size() == 1) {

                final String contentOfReceiptString = ebms3SignalMessage.getReceipt().getAny().get(0);

                try {
                    if (!reliability.isNonRepudiation()) {
                        XMLInputFactory inputFactory = xmlUtil.getXmlInputFactory();
                        StreamSource source = new StreamSource(new ByteArrayInputStream(contentOfReceiptString.getBytes()));
                        XMLStreamReader streamReader = inputFactory.createXMLStreamReader(source);
                        final Ebms3UserMessage ebms3UserMessage = this.jaxbContext.createUnmarshaller().unmarshal(streamReader, Ebms3UserMessage.class).getValue();
                        streamReader.close();

                        Node node = (Node) request.getSOAPHeader().getChildElements(ObjectFactory._Messaging_QNAME).next();
                        XMLStreamReader reader = xmlUtil.getXmlStreamReaderFromNode(node);
                        final Ebms3UserMessage ebms3UserMessageInRequest = this.jaxbContext.createUnmarshaller().unmarshal(reader, Ebms3Messaging.class).getValue().getUserMessage();
                        reader.close();

                        if (!ebms3UserMessage.equals(ebms3UserMessageInRequest)) {
                            ReliabilityChecker.LOG.warn("Reliability check failed, the user message in the request does not match the user message in the response.");
                            return matcher.fails();
                        }

                        return CheckResult.OK;
                    }

                    final Iterator elementIterator = response.getSOAPHeader().getChildElements(new QName(WSConstants.WSSE_NS, WSConstants.WSSE_LN));

                    if (!elementIterator.hasNext()) {
                        LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_INVALID_WITH_NO_SECURITY_HEADER, messageId);
                        throw EbMS3ExceptionBuilder.getInstance()
                                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                                .message("Invalid NonRepudiationInformation: No security header found")
                                .refToMessageId(messageId)
                                .mshRole(MSHRole.SENDING)
                                .signalMessageId(messageId)
                                .build();
                    }
                    final Element securityHeaderResponse = (Element) elementIterator.next();

                    if (elementIterator.hasNext()) {
                        LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_INVALID_WITH_MULTIPLE_SECURITY_HEADERS, messageId);
                        throw EbMS3ExceptionBuilder.getInstance()
                                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                                .message("Invalid NonRepudiationInformation: Multiple security headers found")
                                .refToMessageId(messageId)
                                .mshRole(MSHRole.SENDING)
                                .signalMessageId(messageId)
                                .build();
                    }

                    final String wsuIdOfMEssagingElement = ebms3Messaging.getOtherAttributes().get(new QName(WSConstants.WSU_NS, "Id"));

                    ReliabilityChecker.LOG.debug(wsuIdOfMEssagingElement);

                    // Early check only: it reads the raw security header, where a reference outside any signature would
                    // also be found. That the signature WSS4J verified covers the ebMS header is decided after WSS4J,
                    // by VerifiedSecurityPartsValidator, before the receipt reaches this point.
                    final NodeList nodeList = securityHeaderResponse.getElementsByTagNameNS(WSConstants.SIG_NS, WSConstants.REF_LN);
                    boolean signatureFound = false;
                    for (int i = 0; i < nodeList.getLength(); i++) {
                        final Node node = nodeList.item(i);
                        if (this.compareReferenceIgnoreHashtag(node.getAttributes().getNamedItem("URI").getNodeValue(), wsuIdOfMEssagingElement)) {
                            signatureFound = true;
                            break;
                        }
                    }
                    if (!signatureFound) {
                        LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_INVALID_WITH_MESSAGING_NOT_SIGNED, messageId);
                        LOG.error("Response message [{}]", soapPartToString(response));
                        throw EbMS3ExceptionBuilder.getInstance()
                                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                                .message("Invalid NonRepudiationInformation: eb:Messaging not signed")
                                .refToMessageId(messageId)
                                .mshRole(MSHRole.SENDING)
                                .signalMessageId(messageId)
                                .build();
                    }

                    final Node sentMessageSignedInfo = request.getSOAPHeader().getElementsByTagNameNS(WSConstants.SIG_NS, WSConstants.SIG_INFO_LN).item(0);
                    final List<SignatureReference> referencesFromSecurityHeader = nonRepudiationChecker.getNonRepudiationDetailsFromSecurityInfoNode(sentMessageSignedInfo);
                    final Node nonRepudiationDetailsNode = getNonRepudiationDetailsNodeFromReceipt(response, messageId);
                    final List<SignatureReference> referencesFromNonRepudiationInformation = nonRepudiationChecker.getNonRepudiationDetailsFromReceipt(nonRepudiationDetailsNode);

                    if (!nonRepudiationChecker.compareUnorderedReferenceNodeLists(referencesFromSecurityHeader, referencesFromNonRepudiationInformation)) {
                        LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_INVALID_NOT_MATCHING_THE_MESSAGE, soapPartToString(response), soapPartToString(request));
                        throw EbMS3ExceptionBuilder.getInstance()
                                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                                .message("Invalid NonRepudiationInformation: non repudiation information and request message do not match")
                                .refToMessageId(messageId)
                                .mshRole(MSHRole.SENDING)
                                .signalMessageId(messageId)
                                .build();
                    }

                    LOG.businessInfo(DomibusMessageCode.BUS_RELIABILITY_SUCCESSFUL, messageId);
                    return CheckResult.OK;
                } catch (final JAXBException | XMLStreamException | SOAPException | TransformerException e) {
                    ReliabilityChecker.LOG.error("", e);
                }

            } else {
                LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_RECEIPT_INVALID_EMPTY, messageId);
                throw EbMS3ExceptionBuilder.getInstance()
                        .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                        .message("There is no content inside the receipt element received by the responding gateway")
                        .refToMessageId(messageId)
                        .mshRole(MSHRole.SENDING)
                        .signalMessageId(messageId)
                        .build();
            }

        }
        LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_GENERAL_ERROR, messageId);
        return matcher.fails();

    }

    /**
     * Requires the receipt to be about the message that was sent: its {@code RefToMessageId} must be the id of that
     * message. A genuine receipt for another message proves nothing about this one.
     *
     * @param sentMessageId   the id of the message that was sent; a receipt is never accepted for a blank id
     * @param receiptSignal   the signal carrying the receipt
     * @param signalMessageId the id of the signal, used for reporting
     * @throws EbMS3Exception with error EBMS_0302 when the receipt refers to another message, or to none
     */
    protected void validateReceiptRefersToSentMessage(final String sentMessageId, final Ebms3SignalMessage receiptSignal, final String signalMessageId) throws EbMS3Exception {
        final String trimmedSentMessageId = StringUtils.trim(sentMessageId);
        String refToMessageId = null;
        if (receiptSignal.getMessageInfo() != null) {
            refToMessageId = StringUtils.trim(receiptSignal.getMessageInfo().getRefToMessageId());
        }
        if (StringUtils.isNotBlank(trimmedSentMessageId) && StringUtils.equals(trimmedSentMessageId, refToMessageId)) {
            LOG.debug("The receipt refers to the sent message [{}]", trimmedSentMessageId);
            return;
        }
        LOG.error("The receipt [{}] refers to message [{}] and not to the sent message [{}]", signalMessageId, refToMessageId, trimmedSentMessageId);
        throw EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                .message("Invalid receipt: it refers to message [" + refToMessageId + "] and not to the sent message [" + trimmedSentMessageId + "]")
                .refToMessageId(signalMessageId)
                .mshRole(MSHRole.SENDING)
                .signalMessageId(signalMessageId)
                .build();
    }

    /**
     * Returns the {@code NonRepudiationInformation} of the receipt: the one inside the receipt of the ebMS header of
     * the response ({@code eb:Messaging/eb:SignalMessage/eb:Receipt}). That header block is the one the signature of
     * the response covers, so its content is what the signer vouches for.
     * <p>
     * An element of that name anywhere else in the envelope, for instance in an extra SOAP header, is not the proof of
     * the receipt and is never read.
     * <p>
     * The receipt is the one of the first signal of the header, found the way {@link MessageUtil} finds it when the
     * response is read. The {@code RefToMessageId} checked against the sent message is the one of that signal, so the
     * proof comes from the same signal: a proof carried by another signal of the header is not the proof of the receipt
     * that names the sent message.
     *
     * @param response  the SOAP message carrying the receipt
     * @param messageId the id of the receipt signal, used for reporting
     * @return the {@code NonRepudiationInformation} element of the receipt
     * @throws EbMS3Exception with error EBMS_0302 when the receipt does not have exactly one such element, or with
     *                        error EBMS_0009 when the response does not have exactly one {@code eb:Messaging} header
     * @throws SOAPException  when the response cannot be read
     */
    protected Node getNonRepudiationDetailsNodeFromReceipt(final SOAPMessage response, final String messageId) throws EbMS3Exception, SOAPException {
        final Element soapEnvelope = (Element) DOMUtils.getDomElement(response.getSOAPPart().getEnvelope());
        final Element messagingElement = messageUtil.getSingleMessagingElement(soapEnvelope);

        final List<Element> nonRepudiationInformationElements = new ArrayList<>();
        final Element receiptElement = getReceiptOfTheSignalTheResponseIsReadFrom(messagingElement);
        if (receiptElement != null) {
            nonRepudiationInformationElements.addAll(DOMUtils.getChildrenWithName(receiptElement, NonRepudiationConstants.NS_NRR, NonRepudiationConstants.NRR_LN));
        }

        if (nonRepudiationInformationElements.isEmpty()) {
            LOG.businessError(DomibusMessageCode.BUS_RELIABILITY_INVALID_WITH_NO_SECURITY_HEADER, messageId);
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("Invalid NonRepudiationInformation: No element found")
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .signalMessageId(messageId)
                    .build();
        }
        if (nonRepudiationInformationElements.size() > 1) {
            LOG.error("The receipt [{}] has [{}] NonRepudiationInformation elements; exactly one is expected", messageId, nonRepudiationInformationElements.size());
            throw EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0302)
                    .message("Invalid NonRepudiationInformation: More than one element found")
                    .refToMessageId(messageId)
                    .mshRole(MSHRole.SENDING)
                    .signalMessageId(messageId)
                    .build();
        }
        return nonRepudiationInformationElements.get(0);
    }


    /**
     * Returns the receipt of the first signal of the ebMS header. It is looked up exactly as {@link MessageUtil} looks
     * it up to read the response, so that it is the receipt whose signal was checked against the sent message.
     *
     * @param messagingElement the ebMS header of the response; may be {@code null}
     * @return the receipt element, or {@code null} when the header has no signal or its first signal has no receipt
     */
    private Element getReceiptOfTheSignalTheResponseIsReadFrom(final Element messagingElement) {
        if (messagingElement == null) {
            LOG.debug("The response has no eb:Messaging header: there is no receipt to read the proof from");
            return null;
        }
        final Node signalMessageNode = domibusDomUtil.getFirstChild(messagingElement, MessageUtil.SIGNAL_MESSAGE);
        if (signalMessageNode == null) {
            LOG.debug("The eb:Messaging header of the response has no signal: there is no receipt to read the proof from");
            return null;
        }
        final Node receiptNode = domibusDomUtil.getFirstChild(signalMessageNode, MessageUtil.RECEIPT);
        if (!(receiptNode instanceof Element)) {
            LOG.debug("The first signal of the response has no receipt: there is no receipt to read the proof from");
            return null;
        }
        return (Element) receiptNode;
    }

    protected String soapPartToString(SOAPMessage soapMessage) {
        if (soapMessage == null) {
            return null;
        }
        try (StringWriter stringWriter = new StringWriter()) {
            Transformer transformer = xmlUtil.getTransformerFactory().newTransformer();
            transformer.transform(new DOMSource(soapMessage.getSOAPPart()), new StreamResult(stringWriter));
            return stringWriter.toString();
        } catch (IOException | TransformerException e) {
            LOG.warn("Couldn't get soap part", e);
        }
        return null;
    }

    protected String getMessageId(Ebms3SignalMessage ebms3SignalMessage) {
        if (ebms3SignalMessage == null || ebms3SignalMessage.getMessageInfo() == null) {
            return null;
        }
        return ebms3SignalMessage.getMessageInfo().getMessageId();
    }

    /**
     * Compares two contentIds but ignores hashtags that were used for referencing inside a document
     *
     * @param referenceId the id with an hashtag
     * @param contentId   the id of the content to match
     * @return {@code true} in case both values are equal (ignoring the hashtag), else {@link false}
     */
    private boolean compareReferenceIgnoreHashtag(final String referenceId, final String contentId) {
        return referenceId.substring(1).equals(contentId);
    }

    public enum CheckResult {
        OK, SEND_FAIL, PULL_FAILED, WAITING_FOR_CALLBACK, ABORT
    }

    /**
     * This method is responsible for the ebMS3 error handling (creation of errorlogs and marking message as sent)
     *
     * @param exceptionToHandle the exception {@link EbMS3Exception} that needs to be handled
     * @param userMessage       the userMessage the exception belongs to
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleEbms3Exception(final EbMS3Exception exceptionToHandle, final UserMessage userMessage) {
        exceptionToHandle.setRefToMessageId(userMessage.getMessageId());

        this.errorLogService.createErrorLog(exceptionToHandle, MSHRole.SENDING, userMessage);
        // The backends are notified that an error occurred in the UpdateRetryLoggingService
    }
}
