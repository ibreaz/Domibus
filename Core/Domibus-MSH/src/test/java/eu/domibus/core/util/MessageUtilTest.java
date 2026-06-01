package eu.domibus.core.util;

import eu.domibus.api.ebms3.model.*;
import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.messaging.MessagingException;
import eu.domibus.api.model.*;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.ebms3.SoapElementsExtractorUtilImpl;
import jakarta.xml.soap.SOAPHeader;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import javax.xml.namespace.QName;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;
import javax.xml.namespace.QName;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.TransformerException;
import java.util.*;

import static eu.domibus.core.util.MessageUtil.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
public class MessageUtilTest {

    public static final String RESULT = "RESULT";
    @InjectMocks
    MessageUtil messageUtil;

    @Mock
    XMLUtil xmlUtil;

    @Mock
    JAXBContext jaxbContextEBMS;

    @Mock
    JAXBContext jaxbContextMessageFragment;

    @Mock
    DomibusDateFormatter domibusDateFormatter;

    @Mock
    SoapUtil soapUtil;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomibusDomUtil domibusDomUtil;

    @Mock
    SecurityProfileService securityProfileService;

    @Mock
    SoapElementsExtractorUtilImpl soapElementsExtractorUtil;

    @Test
    @Disabled("EDELIVERY-16641")
    @SuppressWarnings("unchecked")
    public void getMessaging() throws Exception {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        Node node = mock(Node.class);
        XMLStreamReader reader = mock(XMLStreamReader.class);
        Unmarshaller unmarshaller = mock(Unmarshaller.class);
        JAXBElement<Ebms3Messaging> root = (JAXBElement<Ebms3Messaging>) mock(JAXBElement.class);
        Ebms3Messaging expectedMessaging = new Ebms3Messaging();

        SOAPHeader header = mock(SOAPHeader.class);
        when(soapMessage.getSOAPHeader()).thenReturn(header);
        Iterator<Node> iterator = mock(Iterator.class);
        when(header.getChildElements(ObjectFactory._Messaging_QNAME)).thenReturn((Iterator) iterator);
        when(iterator.hasNext()).thenReturn(true, false);
        when(iterator.next()).thenReturn(node);
        when(xmlUtil.getXmlStreamReaderFromNode(node)).thenReturn(reader);
        when(jaxbContextEBMS.createUnmarshaller()).thenReturn(unmarshaller);
        when(unmarshaller.unmarshal(reader)).thenReturn(root);
        when(root.getValue()).thenReturn(expectedMessaging);

        Assertions.assertEquals(expectedMessaging, messageUtil.getMessaging(soapMessage));
        verify(reader).close();
    }

    @Test
    public void getMessagingWithDom() throws Exception {
        Node messagingNode = mock(Node.class);
        Ebms3SignalMessage signalMessage = mock(Ebms3SignalMessage.class);
        Ebms3UserMessage userMessage = mock(Ebms3UserMessage.class);
        Map<QName, String> otherAttributes = new HashMap<>();
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(signalMessage).when(spyUtil).createSignalMessage(messagingNode);
        doReturn(userMessage).when(spyUtil).createUserMessage(messagingNode);
        doReturn(otherAttributes).when(spyUtil).getOtherAttributes(messagingNode);
        assertNotNull(spyUtil.getMessagingWithDom(messagingNode));
    }

    @Test
    public void getNodeMessagingWithDom_domibusCoreException() throws Exception {
        Node messagingNode = mock(Node.class);
        MessageUtil spyUtil = spy(messageUtil);
        doThrow(new DomibusCoreException(DomibusCoreErrorCode.DOM_003, "Error")).when(spyUtil).createSignalMessage(messagingNode);
        try {
            spyUtil.getMessagingWithDom(messagingNode);
            fail();
        } catch (DomibusCoreException e) {
            assertThat(e.getError(), is(DomibusCoreErrorCode.DOM_003));
        }
    }

    @Test
    public void createUserMessage() {
        Node messagingNode = mock(Node.class);
        Node userMessageNode = mock(Node.class);
        Ebms3MessageInfo messageInfo = mock(Ebms3MessageInfo.class);
        Ebms3PartyInfo partyInfo = mock(Ebms3PartyInfo.class);
        Ebms3CollaborationInfo collaborationInfo = mock(Ebms3CollaborationInfo.class);
        Ebms3MessageProperties messageProperties = mock(Ebms3MessageProperties.class);
        Ebms3PayloadInfo payloadInfo = mock(Ebms3PayloadInfo.class);
        DomibusDomUtil domibusDomUtilMock = mock(DomibusDomUtil.class);
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(userMessageNode).when(domibusDomUtilMock).getFirstChild(messagingNode, "UserMessage");
        doReturn("mpc").when(spyUtil).getAttribute(userMessageNode, "mpc");
        doReturn(messageInfo).when(spyUtil).createMessageInfo(userMessageNode);
        doReturn(partyInfo).when(spyUtil).createPartyInfo(userMessageNode);
        doReturn(collaborationInfo).when(spyUtil).createCollaborationInfo(userMessageNode);
        doReturn(messageProperties).when(spyUtil).createMessageProperties(userMessageNode);
        doReturn(payloadInfo).when(spyUtil).createPayloadInfo(userMessageNode);
        spyUtil.domibusDomUtil = domibusDomUtilMock;
        assertNotNull(spyUtil.createUserMessage(messagingNode));
    }

    @Test
    public void createUserMessage_null() {
        Node messagingNode = mock(Node.class);
        DomibusDomUtil domibusDomUtilMock = mock(DomibusDomUtil.class);
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(null).when(domibusDomUtilMock).getFirstChild(messagingNode, "UserMessage");
        spyUtil.domibusDomUtil = domibusDomUtilMock;
        assertNull(spyUtil.createUserMessage(messagingNode));
    }

    @Test
    public void createPayloadInfo() {
        Node payloadInfoNode = mock(Node.class);
        Node userMessageNode = mock(Node.class);
        final String PART_INFO = "PartInfo";
        final List<Node> partInfoNodes = new ArrayList<>();
        partInfoNodes.add(userMessageNode);

        when(domibusDomUtil.getFirstChild(userMessageNode, PAYLOAD_INFO)).thenReturn(payloadInfoNode);
        when(domibusDomUtil.getChildren(payloadInfoNode, PART_INFO)).thenReturn(partInfoNodes);

        assertNotNull(messageUtil.createPayloadInfo(userMessageNode));
    }

    @Test
    public void createPayloadInfo_null() {
        Node userMessageNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(userMessageNode, PAYLOAD_INFO)).thenReturn(null);
        assertNull(messageUtil.createPayloadInfo(userMessageNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createPartProperties() {
        Node partInfoNode = mock(Node.class);
        Node partPropertiesNode = mock(Node.class);
        Ebms3Property property = mock(Ebms3Property.class);
        final String PART_PROPERTIES = "PartProperties";
        final String PROPERTY = "Property";
        final List<Node> propertyNodes = new ArrayList<>();
        propertyNodes.add(partInfoNode);

        when(domibusDomUtil.getFirstChild(partInfoNode, PART_PROPERTIES)).thenReturn(partPropertiesNode);
        when(domibusDomUtil.getChildren(partPropertiesNode, PROPERTY)).thenReturn(propertyNodes);
        when(messageUtil.createProperty(propertyNodes.get(0))).thenReturn(property);

        assertNotNull(messageUtil.createPartProperties(partInfoNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createProperty() {
        Node propertyNode = mock(Node.class);
        final String NAME = "name";
        final String TYPE = "type";

        when(messageUtil.getAttribute(propertyNode, NAME)).thenReturn("name1");
        when(messageUtil.getAttribute(propertyNode, TYPE)).thenReturn("type1");
        when(domibusDomUtil.getTextContent(propertyNode)).thenReturn("value1");

        assertNotNull(messageUtil.createProperty(propertyNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createMessageProperties() {
        Node messagePropertiesNode = mock(Node.class);
        Node userMessageNode = mock(Node.class);
        Ebms3Property property = mock(Ebms3Property.class);
        final String PROPERTY = "Property";
        final List<Node> propertyNodes = new ArrayList<>();
        propertyNodes.add(userMessageNode);

        when(domibusDomUtil.getFirstChild(userMessageNode, MESSAGE_PROPERTIES)).thenReturn(messagePropertiesNode);
        when(domibusDomUtil.getChildren(messagePropertiesNode, PROPERTY)).thenReturn(propertyNodes);
        when(messageUtil.createProperty(propertyNodes.get(0))).thenReturn(property);

        assertNotNull(messageUtil.createMessageProperties(userMessageNode));
    }

    @Test
    public void createMessageProperties_null() {
        Node userMessageNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(userMessageNode, MESSAGE_PROPERTIES)).thenReturn(null);
        assertNull(messageUtil.createMessageProperties(userMessageNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createCollaborationInfo() {
        Node collaborationInfoNode = mock(Node.class);
        Node userMessageNode = mock(Node.class);
        Ebms3Service service = mock(Ebms3Service.class);
        Ebms3AgreementRef agreement = mock(Ebms3AgreementRef.class);
        final String CONVERSATION_ID = "ConversationId";
        final String ACTION = "Action";

        when(domibusDomUtil.getFirstChild(userMessageNode, COLLABORATION_INFO)).thenReturn(collaborationInfoNode);
        when(messageUtil.createService(collaborationInfoNode)).thenReturn(service);
        when(domibusDomUtil.getFirstChildValue(collaborationInfoNode, CONVERSATION_ID)).thenReturn("id");
        when(domibusDomUtil.getFirstChildValue(collaborationInfoNode, ACTION)).thenReturn("action1");
        when(messageUtil.createAgreementRef(collaborationInfoNode)).thenReturn(agreement);

        assertNotNull(messageUtil.createCollaborationInfo(userMessageNode));
    }

    @Test
    public void createCollaborationInfo_null() {
        Node userMessageNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(userMessageNode, COLLABORATION_INFO)).thenReturn(null);
        assertNull(messageUtil.createCollaborationInfo(userMessageNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createAgreementRef() {
        Node collaborationInfoNode = mock(Node.class);
        Node agreementRefNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(collaborationInfoNode, "AgreementRef")).thenReturn(agreementRefNode);
        when(messageUtil.getAttribute(agreementRefNode, "type")).thenReturn("serviceType");
        when(domibusDomUtil.getTextContent(agreementRefNode)).thenReturn("serviceValue");
        assertNotNull(messageUtil.createAgreementRef(collaborationInfoNode));
    }

    @Test
    public void createAgreementRef_null() {
        Node collaborationInfoNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(collaborationInfoNode, "AgreementRef")).thenReturn(null);
        assertNull(messageUtil.createAgreementRef(collaborationInfoNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createService() {
        Node collaborationInfoNode = mock(Node.class);
        Node serviceNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(collaborationInfoNode, "Service")).thenReturn(serviceNode);
        when(messageUtil.getAttribute(serviceNode, "type")).thenReturn("serviceType");
        when(domibusDomUtil.getTextContent(serviceNode)).thenReturn("serviceValue");
        assertNotNull(messageUtil.createService(collaborationInfoNode));
    }

    @Test
    public void createService_null() {
        Node collaborationInfoNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(collaborationInfoNode, "Service")).thenReturn(null);
        assertNull(messageUtil.createService(collaborationInfoNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createPartyInfo() {
        Node userMessageNode = mock(Node.class);
        Node partyInfoNode = mock(Node.class);
        Ebms3From from = mock(Ebms3From.class);
        Ebms3To to = mock(Ebms3To.class);
        when(domibusDomUtil.getFirstChild(userMessageNode, "PartyInfo")).thenReturn(partyInfoNode);
        when(messageUtil.createFrom(partyInfoNode)).thenReturn(from);
        when(messageUtil.createTo(partyInfoNode)).thenReturn(to);
        assertNotNull(messageUtil.createPartyInfo(userMessageNode));
    }

    @Test
    public void createPartyInfo_null() {
        Node userMessageNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(userMessageNode, "PartyInfo")).thenReturn(null);
        assertNull(messageUtil.createPartyInfo(userMessageNode));
    }

    @Test
    public void createTo() {
        Node partyInfoNode = mock(Node.class);
        Node toNode = mock(Node.class);
        PartyId partyId = mock(PartyId.class);
        Set<PartyId> partyIds = new HashSet<>();
        partyIds.add(partyId);
        when(domibusDomUtil.getFirstChild(partyInfoNode, "To")).thenReturn(toNode);
        when(domibusDomUtil.getFirstChildValue(toNode, "Role")).thenReturn("UserRole");
        // Use spy to stub createPartyIds if needed
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(partyIds).when(spyUtil).createPartyIds(toNode);
        assertNotNull(spyUtil.createTo(partyInfoNode));
    }

    @Test
    public void createTo_null() {
        Node partyInfoNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(partyInfoNode, "To")).thenReturn(null);
        assertNull(messageUtil.createTo(partyInfoNode));
    }

    @Test
    public void createFrom() {
        Node partyInfoNode = mock(Node.class);
        Node fromNode = mock(Node.class);
        PartyId partyId = mock(PartyId.class);
        Set<PartyId> partyIds = new HashSet<>();
        partyIds.add(partyId);
        when(domibusDomUtil.getFirstChild(partyInfoNode, "From")).thenReturn(fromNode);
        when(domibusDomUtil.getFirstChildValue(fromNode, "Role")).thenReturn("UserRole");
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(partyIds).when(spyUtil).createPartyIds(fromNode);
        assertNotNull(spyUtil.createFrom(partyInfoNode));
    }

    @Test
    public void createFrom_null() {
        Node partyInfoNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(partyInfoNode, "From")).thenReturn(null);
        assertNull(messageUtil.createFrom(partyInfoNode));
    }

    @Test
    public void createPartyIds() {
        Node parent = mock(Node.class);
        Node partyIdNode = mock(Node.class);
        Ebms3PartyId partyId = mock(Ebms3PartyId.class);
        List<Node> partyIdNodes = new ArrayList<>();
        partyIdNodes.add(partyIdNode);
        when(domibusDomUtil.getChildren(parent, "PartyId")).thenReturn(partyIdNodes);
        MessageUtil spyUtil = spy(messageUtil);
        doReturn(partyId).when(spyUtil).createPartyId(partyIdNode);
        assertNotNull(spyUtil.createPartyIds(parent));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createPartyId() {
        Node partyIdNode = mock(Node.class);
        when(messageUtil.getAttribute(partyIdNode, "type")).thenReturn("partyType");
        when(domibusDomUtil.getTextContent(partyIdNode)).thenReturn("partyValue");
        assertNotNull(messageUtil.createPartyId(partyIdNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createSignalMessage() throws SOAPException {
        Node messagingNode = mock(Node.class);
        Node signalNode = mock(Node.class);
        Ebms3MessageInfo messageInfo = mock(Ebms3MessageInfo.class);
        Ebms3Receipt receipt = mock(Ebms3Receipt.class);
        Ebms3PullRequest pullRequest = mock(Ebms3PullRequest.class);
        Ebms3Error error = mock(Ebms3Error.class);
        Set<Ebms3Error> errors = new HashSet<>();
        errors.add(error);
        when(domibusDomUtil.getFirstChild(messagingNode, "SignalMessage")).thenReturn(signalNode);
        when(messageUtil.createMessageInfo(signalNode)).thenReturn(messageInfo);
        when(messageUtil.createReceipt(signalNode)).thenReturn(receipt);
        when(messageUtil.createPullRequest(signalNode)).thenReturn(pullRequest);
        when(messageUtil.createErrors(signalNode)).thenReturn(errors);
        assertNotNull(messageUtil.createSignalMessage(messagingNode));
    }

    @Test
    public void createSignalMessage_null() throws SOAPException {
        Node messagingNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(messagingNode, "SignalMessage")).thenReturn(null);
        assertNull(messageUtil.createSignalMessage(messagingNode));
    }

    @Test
    public void getOtherAttributes() {
        Node messagingNode = mock(Node.class);
        NamedNodeMap attributes = mock(NamedNodeMap.class);
        Node namedItemNS = mock(Node.class);
        final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
        when(messagingNode.getAttributes()).thenReturn(attributes);
        when(attributes.getNamedItemNS(WSU_NS, "Id")).thenReturn(namedItemNS);
        assertNotNull(messageUtil.getOtherAttributes(messagingNode));
    }

    @Test
    public void getOtherAttributes_noAttribute() {
        Node messagingNode = mock(Node.class);
        when(messagingNode.getAttributes()).thenReturn(null);
        assertNull(messageUtil.getOtherAttributes(messagingNode));
    }

    @Test
    public void getOtherAttributes_noItem() {
        Node messagingNode = mock(Node.class);
        NamedNodeMap attributes = mock(NamedNodeMap.class);
        final String WSU_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
        when(messagingNode.getAttributes()).thenReturn(attributes);
        when(attributes.getNamedItemNS(WSU_NS, "Id")).thenReturn(null);
        assertNull(messageUtil.getOtherAttributes(messagingNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createErrors() {
        Node signalNode = mock(Node.class);
        Node errorNode = mock(Node.class);
        Ebms3Error error = mock(Ebms3Error.class);
        final List<Node> errorNodeList = new ArrayList<>();
        errorNodeList.add(errorNode);
        when(domibusDomUtil.getChildren(signalNode, "Error")).thenReturn(errorNodeList);
        when(messageUtil.createError(errorNode)).thenReturn(error);
        assertNotNull(messageUtil.createErrors(signalNode));
    }

    @Test
    public void createErrors_null() {
        Node signalNode = mock(Node.class);
        final List<Node> errorNodeList = new ArrayList<>();
        when(domibusDomUtil.getChildren(signalNode, "Error")).thenReturn(errorNodeList);
        assertTrue(messageUtil.createErrors(signalNode).isEmpty());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createError() {
        Node errorNode = mock(Node.class);
        Ebms3Description description = mock(Ebms3Description.class);
        final String CATEGORY = "category";
        final String ERROR_CODE = "errorCode";
        final String ORIGIN = "origin";
        final String REF_TO_MESSAGE_IN_ERROR = "refToMessageInError";
        final String SEVERITY = "severity";
        final String SHORT_DESCRIPTION = "shortDescription";
        when(messageUtil.getAttribute(errorNode, CATEGORY)).thenReturn("category1");
        when(messageUtil.getAttribute(errorNode, ERROR_CODE)).thenReturn("Error_001");
        when(messageUtil.getAttribute(errorNode, ORIGIN)).thenReturn("origin1");
        when(messageUtil.getAttribute(errorNode, REF_TO_MESSAGE_IN_ERROR)).thenReturn("ref");
        when(messageUtil.getAttribute(errorNode, SEVERITY)).thenReturn("severity1");
        when(messageUtil.getAttribute(errorNode, SHORT_DESCRIPTION)).thenReturn("shortDesc");
        when(messageUtil.createDescription(errorNode)).thenReturn(description);
        when(messageUtil.getErrorDetail(errorNode)).thenReturn("error1");
        assertNotNull(messageUtil.createError(errorNode));
    }

    @Test
    public void getErrorDetail() {
        Node errorNode = mock(Node.class);
        Node errorDetailNode = mock(Node.class);
        final String ERROR_DETAIL = "ErrorDetail";
        final String textContent = "Error1";
        when(domibusDomUtil.getFirstChild(errorNode, ERROR_DETAIL)).thenReturn(errorDetailNode);
        when(domibusDomUtil.getTextContent(errorDetailNode)).thenReturn(textContent);
        Assertions.assertEquals(textContent, messageUtil.getErrorDetail(errorNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createDescription() {
        Node errorNode = mock(Node.class);
        Node description = mock(Node.class);
        final String LANG = "lang";
        final String textContent = "Error1";
        when(domibusDomUtil.getFirstChild(errorNode, DESCRIPTION)).thenReturn(description);
        when(messageUtil.getAttribute(description, LANG)).thenReturn("English");
        when(domibusDomUtil.getTextContent(description)).thenReturn(textContent);
        assertNotNull(messageUtil.createDescription(errorNode));
    }

    @Test
    public void createDescription_null() {
        Node errorNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(errorNode, DESCRIPTION)).thenReturn(null);
        assertNull(messageUtil.createDescription(errorNode));
    }

    @Test
    public void getAttribute() {
        Node referenceNode = mock(Node.class);
        NamedNodeMap attributes = mock(NamedNodeMap.class);
        Node uri = mock(Node.class);
        String attributeName = "attribute1";

        when(referenceNode.getAttributes()).thenReturn(attributes);
        when(attributes.getNamedItem(attributeName)).thenReturn(uri);
        when(domibusDomUtil.getTextContent(uri)).thenReturn(RESULT);

        assertThat(messageUtil.getAttribute(referenceNode, attributeName), is(RESULT));
    }

    @Test
    public void getAttribute_noAttribute() {
        Node referenceNode = mock(Node.class);
        String attributeName = "attribute1";

        when(referenceNode.getAttributes()).thenReturn(null);

        assertNull(messageUtil.getAttribute(referenceNode, attributeName));
    }

    @Test
    public void getAttribute_noUri() {
        Node referenceNode = mock(Node.class);
        NamedNodeMap attributes = mock(NamedNodeMap.class);
        String attributeName = "attribute1";

        when(referenceNode.getAttributes()).thenReturn(attributes);
        when(attributes.getNamedItem(attributeName)).thenReturn(null);

        messageUtil.getAttribute(referenceNode, attributeName);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createReceipt() throws SOAPException {
        Node signalNode = mock(Node.class);
        Node receiptNode = mock(Node.class);
        String nonRepudiationInformation = "nonRepudiationInfo";
        String userMessageFromReceipt = "userMessageFromReceipt";

        when(domibusDomUtil.getFirstChild(signalNode, RECEIPT)).thenReturn(receiptNode);
        when(messageUtil.getNonRepudiationInformationFromReceipt(receiptNode)).thenReturn(nonRepudiationInformation);
        when(messageUtil.getUserMessageFromReceipt(receiptNode)).thenReturn(userMessageFromReceipt);

        assertNotNull(messageUtil.createReceipt(signalNode));
    }

    @Test
    public void createReceipt_null() throws SOAPException {
        Node signalNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(signalNode, RECEIPT)).thenReturn(null);
        assertNull(messageUtil.createReceipt(signalNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getNonRepudiationInformationFromReceipt_ok() throws TransformerException, SOAPException {
        Node nonRepudiationInformationNode = mock(Node.class);
        Node receiptNode = mock(Node.class);

        when(domibusDomUtil.getFirstChild(receiptNode, NON_REPUDIATION_INFORMATION)).thenReturn(nonRepudiationInformationNode);
        when(messageUtil.nodeToString(nonRepudiationInformationNode)).thenReturn(NON_REPUDIATION_INFORMATION);

        assertThat(messageUtil.getNonRepudiationInformationFromReceipt(receiptNode), is(NON_REPUDIATION_INFORMATION));
    }

    @Test
    public void getNonRepudiationInformationFromReceipt_null() throws SOAPException {
        Node receiptNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(receiptNode, NON_REPUDIATION_INFORMATION)).thenReturn(null);
        assertNull(messageUtil.getNonRepudiationInformationFromReceipt(receiptNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void getNonRepudiationInformationFromReceipt_exception() throws TransformerException {
        Node nonRepudiationInformationNode = mock(Node.class);
        Node receiptNode = mock(Node.class);

        when(domibusDomUtil.getFirstChild(receiptNode, NON_REPUDIATION_INFORMATION)).thenReturn(nonRepudiationInformationNode);
        when(messageUtil.nodeToString(nonRepudiationInformationNode)).thenThrow(new TransformerException("Error when transform Node to String"));

        Assertions.assertThrows(SOAPException.class, () -> messageUtil.getNonRepudiationInformationFromReceipt(receiptNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getUserMessageFromReceipt_ok() throws TransformerException, SOAPException {
        Node userMessageNode = mock(Node.class);
        Node receiptNode = mock(Node.class);

        when(domibusDomUtil.getFirstChild(receiptNode, USER_MESSAGE)).thenReturn(userMessageNode);
        when(messageUtil.nodeToString(userMessageNode)).thenReturn(USER_MESSAGE);

        assertThat(messageUtil.getUserMessageFromReceipt(receiptNode), is(USER_MESSAGE));
    }

    @Test
    public void getUserMessageFromReceipt_null() throws SOAPException {
        Node receiptNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(receiptNode, USER_MESSAGE)).thenReturn(null);
        assertNull(messageUtil.getUserMessageFromReceipt(receiptNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void getUserMessageFromReceipt_exception() throws TransformerException {
        Node userMessageNode = mock(Node.class);
        Node receiptNode = mock(Node.class);

        when(domibusDomUtil.getFirstChild(receiptNode, USER_MESSAGE)).thenReturn(userMessageNode);
        when(messageUtil.nodeToString(userMessageNode)).thenThrow(new TransformerException("Error when transform Node to String"));

        Assertions.assertThrows(SOAPException.class, () -> messageUtil.getUserMessageFromReceipt(receiptNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createPullRequest() {
        Node signalNode = mock(Node.class);
        Node pullRequestNode = mock(Node.class);
        final String PULL_REQUEST = "PullRequest";

        when(domibusDomUtil.getFirstChild(signalNode, PULL_REQUEST)).thenReturn(pullRequestNode);
        when(messageUtil.getAttribute(pullRequestNode, "mpc")).thenReturn("mpc");

        assertNotNull(messageUtil.createPullRequest(signalNode));
    }

    @Test
    public void createPullRequest_null() {
        Node signalNode = mock(Node.class);
        final String PULL_REQUEST = "PullRequest";

        when(domibusDomUtil.getFirstChild(signalNode, PULL_REQUEST)).thenReturn(null);

        assertNull(messageUtil.createPullRequest(signalNode));
    }

    @Test
    public void createMessageInfo() {
        Node signalNode = mock(Node.class);
        Node messageInfoNode = mock(Node.class);
        final String TIMESTAMP = "Timestamp";
        String timestampString = "1573735205377";
        final String MESSAGE_ID = "MessageId";
        String messageId = "502572a9-0eb5-490e-bc3f-412a1bf41914";
        String refToMessageId = "refMessageId";
        final String REF_TO_MESSAGE_ID = "RefToMessageId";

        when(domibusDomUtil.getFirstChild(signalNode, MESSAGE_INFO)).thenReturn(messageInfoNode);
        when(domibusDateFormatter.fromString(anyString())).thenReturn(new Date());
        when(domibusDomUtil.getFirstChildValue(messageInfoNode, TIMESTAMP)).thenReturn(timestampString);
        when(domibusDomUtil.getFirstChildValue(messageInfoNode, MESSAGE_ID)).thenReturn(messageId);
        when(domibusDomUtil.getFirstChildValue(messageInfoNode, REF_TO_MESSAGE_ID)).thenReturn(refToMessageId);

        assertNotNull(messageUtil.createMessageInfo(signalNode));
    }

    @Test
    public void createMessageInfo_null() {
        Node signalNode = mock(Node.class);
        when(domibusDomUtil.getFirstChild(signalNode, MESSAGE_INFO)).thenReturn(null);
        assertNull(messageUtil.createMessageInfo(signalNode));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getMessageFragment() throws SOAPException, JAXBException, XMLStreamException, TransformerException {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        XMLStreamReader reader = mock(XMLStreamReader.class);
        Node messagingXml = mock(Node.class);
        Unmarshaller unmarshaller = mock(Unmarshaller.class);
        JAXBElement<Ebms3MessageFragmentType> root = (JAXBElement<Ebms3MessageFragmentType>) mock(JAXBElement.class);
        final QName _MessageFragment_QNAME = new QName("http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/", "MessageFragment");
        Iterator<Node> iterator = mock(Iterator.class);
        SOAPHeader header = mock(SOAPHeader.class);

        when(soapMessage.getSOAPHeader()).thenReturn(header);
        when(header.getChildElements(_MessageFragment_QNAME)).thenReturn((Iterator) iterator);
        when(iterator.hasNext()).thenReturn(true, false);
        when(iterator.next()).thenReturn(messagingXml);
        when(xmlUtil.getXmlStreamReaderFromNode(messagingXml)).thenReturn(reader);
        when(jaxbContextMessageFragment.createUnmarshaller()).thenReturn(unmarshaller);
        when(unmarshaller.unmarshal(reader)).thenReturn(root);
        when(root.getValue()).thenReturn(new Ebms3MessageFragmentType());

        assertNotNull(messageUtil.getMessageFragment(soapMessage));
        verify(reader).close();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void getMessageFragment_null() throws SOAPException {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        final QName _MessageFragment_QNAME = new QName("http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/", "MessageFragment");
        Iterator<Node> iterator = mock(Iterator.class);
        SOAPHeader header = mock(SOAPHeader.class);

        when(soapMessage.getSOAPHeader()).thenReturn(header);
        when(header.getChildElements(_MessageFragment_QNAME)).thenReturn((Iterator) iterator);
        when(iterator.hasNext()).thenReturn(false);

        assertNull(messageUtil.getMessageFragment(soapMessage));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getMessageFragment_exception() throws SOAPException {
        SOAPMessage soapMessage = mock(SOAPMessage.class);
        final QName _MessageFragment_QNAME = new QName("http://docs.oasis-open.org/ebxml-msg/ns/v3.0/mf/2010/04/", "MessageFragment");
        SOAPHeader header = mock(SOAPHeader.class);

        when(soapMessage.getSOAPHeader()).thenReturn(header);
        when(header.getChildElements(_MessageFragment_QNAME)).thenThrow(new SOAPException("ERROR"));

        try {
            messageUtil.getMessageFragment(soapMessage);
            fail();
        } catch (MessagingException e) {
            // Nothing to check
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getMessage_exception() throws SOAPException, JAXBException, XMLStreamException, TransformerException {
        SOAPMessage request = mock(SOAPMessage.class);
        // Messaging messaging = mock(Messaging.class); // Not used

        when(messageUtil.getMessaging(request)).thenThrow(new JAXBException("Error marshalling the message", "DOM_001"));

        assertThrows(MessagingException.class, () -> messageUtil.getMessage(request));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getMessage_ok() throws SOAPException, JAXBException, XMLStreamException, TransformerException {
        SOAPMessage request = mock(SOAPMessage.class);
        Ebms3Messaging messaging = mock(Ebms3Messaging.class);

        when(messageUtil.getMessaging(request)).thenReturn(messaging);

        assertNotNull(messageUtil.getMessage(request));
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void nodeToString() throws TransformerException {
        assertThat(messageUtil.nodeToString(null), is(""));
    }
}
