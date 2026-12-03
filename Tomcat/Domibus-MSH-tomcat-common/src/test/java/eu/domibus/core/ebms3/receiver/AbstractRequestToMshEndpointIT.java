package eu.domibus.core.ebms3.receiver;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.core.error.ErrorLogDao;
import eu.domibus.core.error.ErrorLogEntry;
import jakarta.xml.ws.Endpoint;
import org.apache.cxf.jaxws.EndpointImpl;
import org.apache.cxf.transport.http.AbstractHTTPDestination;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.crypto.Merlin;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD;

/**
 * Base of the tests that send a request to the {@code /msh} endpoint the test context publishes, to see what the
 * receiving access point does with it.
 * <p>
 * The request enters through the CXF destination of the endpoint, as an HTTP request does, so the whole server-side
 * chain runs on it: the Domibus interceptors, WSS4J with the keystore and truststore of the test configuration, and
 * the web service with its handlers. Nothing of that chain is mocked or bypassed; only the servlet container is
 * replaced by a mock request and response.
 * <p>
 * The keystore of the test configuration holds the private keys of both the blue access point, which is the one under
 * test, and the red one, so a test can sign a request as either.
 * <p>
 * The endpoint writes an entry in the error log for each request it rejects. Such an entry belongs to no stored
 * message, so deleting the messages of a test does not delete it: the entries written during a test are deleted after
 * it, for the tests that count the entries of the error log.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
abstract class AbstractRequestToMshEndpointIT extends AbstractTomcatTestIT {

    protected static final String SOAP_12_NS = "http://www.w3.org/2003/05/soap-envelope";

    protected static final String SOAP_11_NS = "http://schemas.xmlsoap.org/soap/envelope/";

    protected static final String EBMS_NS = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/";

    private static final String WSSE_NS = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";

    private static final String DEFAULT_MPC = "http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC";

    private static final String PARTY_ID_TYPE = "urn:oasis:names:tc:ebcore:partyid-type:unregistered";

    private static final String RSA_SHA256 = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";

    private static final String SHA256 = "http://www.w3.org/2001/04/xmlenc#sha256";

    @Autowired
    @Qualifier(MSHWebserviceConfiguration.MSH_BEAN_NAME)
    private Endpoint mshEndpoint;

    @Autowired
    private MultiDomainCryptoService multiDomainCryptoService;

    @Autowired
    private ErrorLogDao errorLogDao;

    private Set<Long> errorLogEntryIdsBeforeTest;

    @BeforeEach
    void rememberTheEntriesOfTheErrorLog() {
        errorLogEntryIdsBeforeTest = errorLogDao.findAll().stream()
                .map(ErrorLogEntry::getEntityId)
                .collect(Collectors.toSet());
    }

    @AfterEach
    void deleteTheErrorLogEntriesWrittenDuringTheTest() {
        executeInTransaction(() -> {
            List<ErrorLogEntry> entriesWrittenDuringTheTest = errorLogDao.findAll().stream()
                    .filter(errorLogEntry -> !errorLogEntryIdsBeforeTest.contains(errorLogEntry.getEntityId()))
                    .collect(Collectors.toList());
            errorLogDao.deleteAll(entriesWrittenDuringTheTest);
        });
    }

    /**
     * Sends the SOAP envelope to the {@code /msh} endpoint as the body of an HTTP POST and returns the HTTP response
     * once the endpoint has answered.
     *
     * @param soapEnvelope the serialized SOAP envelope; it is sent as it is
     * @return the HTTP response of the endpoint: its status and the SOAP message it answered with
     */
    protected MockHttpServletResponse postToMshEndpoint(String soapEnvelope) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/domibus/services/msh");
        request.setContextPath("/domibus");
        request.setServletPath("/services");
        request.setPathInfo("/msh");
        request.setContentType("application/soap+xml; charset=UTF-8");
        request.setContent(soapEnvelope.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        EndpointImpl endpoint = (EndpointImpl) mshEndpoint;
        AbstractHTTPDestination destination = (AbstractHTTPDestination) endpoint.getServer().getDestination();
        // The request is served on a thread of its own, as a servlet container serves it. The endpoint binds values to
        // the thread that serves a request and clears them when it is done: on the thread of the test it would find
        // what earlier tests left there (the test context keeps the values of the message being received per thread),
        // and it would clear the domain the test runs in.
        ExecutorService requestThread = Executors.newSingleThreadExecutor();
        try {
            Future<Void> servedRequest = requestThread.submit(() -> {
                destination.invoke(null, request.getServletContext(), request, response);
                return null;
            });
            servedRequest.get();
        } finally {
            requestThread.shutdown();
        }
        return response;
    }

    /**
     * Builds a SOAP 1.2 envelope whose ebMS header carries one signal, and signs its ebMS header and its SOAP body, the
     * parts the security profile requires, with the private key of the given alias.
     *
     * @param signalContent the content of the {@code eb:SignalMessage} element
     * @param signerAlias   the alias of the signing key in the keystore of the test configuration
     * @return the serialized signed envelope
     */
    protected String signedSignal(String signalContent, String signerAlias) throws Exception {
        return signedMessaging("<eb:SignalMessage>" + signalContent + "</eb:SignalMessage>", signerAlias);
    }

    /**
     * Builds a SOAP 1.2 envelope with the given ebMS header, and signs its ebMS header and its SOAP body, the parts the
     * security profile requires, with the private key of the given alias.
     *
     * @param messagingContent the content of the {@code eb:Messaging} element: a signal or a user message
     * @param signerAlias      the alias of the signing key in the keystore of the test configuration
     * @return the serialized signed envelope
     */
    protected String signedMessaging(String messagingContent, String signerAlias) throws Exception {
        Document document = parse(soap12Envelope(messagingContent));
        sign(document, signerAlias, partsTheSecurityProfileRequires());
        return serialize(document);
    }

    /**
     * Builds the same envelope and signs it with a key the test made itself, which is not in the keystore of the test
     * configuration: the certificate of that key is carried in the security header, as for any other signer.
     *
     * @param messagingContent the content of the {@code eb:Messaging} element: a signal or a user message
     * @param privateKey       the key to sign with
     * @param certificate      the certificate of that key
     * @return the serialized signed envelope
     */
    protected String signedMessaging(String messagingContent, PrivateKey privateKey, X509Certificate certificate) throws Exception {
        final String alias = "signer";
        final String password = "signer-password";
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry(alias, privateKey, password.toCharArray(), new Certificate[]{certificate});
        Merlin crypto = new Merlin();
        crypto.setKeyStore(keyStore);

        Document document = parse(soap12Envelope(messagingContent));
        sign(document, crypto, alias, password, partsTheSecurityProfileRequires());
        return serialize(document);
    }

    private String soap12Envelope(String messagingContent) {
        return "<env:Envelope xmlns:env=\"" + SOAP_12_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<env:Header>"
                + "<eb:Messaging env:mustUnderstand=\"true\">" + messagingContent + "</eb:Messaging>"
                + "</env:Header>"
                + "<env:Body/>"
                + "</env:Envelope>";
    }

    private List<WSEncryptionPart> partsTheSecurityProfileRequires() {
        return List.of(
                new WSEncryptionPart("Messaging", EBMS_NS, "Element"),
                new WSEncryptionPart("Body", SOAP_12_NS, "Element"));
    }

    /**
     * A user message without payload that names the red access point as its sender and the blue one, which is the
     * access point under test, as its receiver, on the push leg of the test PMode. Without payload, a signature is all
     * the security profile asks of the message.
     *
     * @param messageId the id of the user message
     * @return the {@code eb:UserMessage} element, to be given as the content of the ebMS header
     */
    protected String userMessageFromRedToBlue(String messageId) {
        return "<eb:UserMessage mpc=\"" + DEFAULT_MPC + "\">"
                + "<eb:MessageInfo>"
                + "<eb:Timestamp>2026-12-02T10:00:00.000Z</eb:Timestamp>"
                + "<eb:MessageId>" + messageId + "</eb:MessageId>"
                + "</eb:MessageInfo>"
                + "<eb:PartyInfo>"
                + "<eb:From>"
                + "<eb:PartyId type=\"" + PARTY_ID_TYPE + "\">domibus-red</eb:PartyId>"
                + "<eb:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/sender</eb:Role>"
                + "</eb:From>"
                + "<eb:To>"
                + "<eb:PartyId type=\"" + PARTY_ID_TYPE + "\">domibus-blue</eb:PartyId>"
                + "<eb:Role>http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/receiver</eb:Role>"
                + "</eb:To>"
                + "</eb:PartyInfo>"
                + "<eb:CollaborationInfo>"
                + "<eb:Service type=\"tc1\">bdx:noprocess</eb:Service>"
                + "<eb:Action>TC1Leg1</eb:Action>"
                + "<eb:ConversationId>" + UUID.randomUUID() + "</eb:ConversationId>"
                + "</eb:CollaborationInfo>"
                + "<eb:MessageProperties>"
                + "<eb:Property name=\"originalSender\">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1</eb:Property>"
                + "<eb:Property name=\"finalRecipient\">urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4</eb:Property>"
                + "</eb:MessageProperties>"
                + "</eb:UserMessage>";
    }

    /**
     * Builds the same message in a SOAP 1.1 envelope, signed with the private key of the given alias. The endpoint
     * accepts SOAP 1.2 envelopes only.
     *
     * @param messagingContent the content of the {@code eb:Messaging} element: a signal or a user message
     * @param signerAlias      the alias of the signing key in the keystore of the test configuration
     * @return the serialized signed envelope
     */
    protected String signedMessagingInSoap11EnvelopeWithSoap12Role(String messagingContent, String signerAlias) throws Exception {
        String envelope = "<s11:Envelope xmlns:s11=\"" + SOAP_11_NS + "\" xmlns:s12=\"" + SOAP_12_NS + "\" xmlns:eb=\"" + EBMS_NS + "\">"
                + "<s11:Header>"
                + "<eb:Messaging>" + messagingContent + "</eb:Messaging>"
                + "</s11:Header>"
                + "<s12:Body/>"
                + "<s11:Body/>"
                + "</s11:Envelope>";
        Document document = parse(envelope);
        sign(document, signerAlias, List.of(
                new WSEncryptionPart("Messaging", EBMS_NS, "Element"),
                new WSEncryptionPart("Body", SOAP_12_NS, "Element")));
        Element securityHeader = (Element) document.getElementsByTagNameNS(WSSE_NS, "Security").item(0);
        securityHeader.setAttributeNS(SOAP_12_NS, "s12:role", "urn:another-role");
        return serialize(document);
    }

    protected Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Adds a {@code wsse:Security} header to the envelope with a signature over the given parts, made with the private
     * key of the given alias and referencing its certificate in a binary security token.
     *
     * @param envelope    the SOAP envelope to sign; it is modified
     * @param signerAlias the alias of the signing key in the keystore of the test configuration
     * @param signedParts the parts of the envelope the signature covers
     */
    protected void sign(Document envelope, String signerAlias, List<WSEncryptionPart> signedParts) throws Exception {
        // the keys of the test keystore are protected with the password the test configuration gives for private keys
        String privateKeyPassword = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD);
        sign(envelope, testKeystoreCrypto(), signerAlias, privateKeyPassword, signedParts);
    }

    private void sign(Document envelope, Crypto crypto, String signerAlias, String privateKeyPassword, List<WSEncryptionPart> signedParts) throws Exception {
        WSSecHeader securityHeader = new WSSecHeader(envelope);
        securityHeader.insertSecurityHeader();
        WSSecSignature signature = new WSSecSignature(securityHeader);
        signature.setUserInfo(signerAlias, privateKeyPassword);
        signature.setKeyIdentifierType(WSConstants.BST_DIRECT_REFERENCE);
        signature.setSignatureAlgorithm(RSA_SHA256);
        signature.setDigestAlgo(SHA256);
        signature.getParts().addAll(signedParts);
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

    private Merlin testKeystoreCrypto() {
        KeyStore keyStore = multiDomainCryptoService.getKeyStore(domainContextProvider.getCurrentDomain());
        Merlin crypto = new Merlin();
        crypto.setKeyStore(keyStore);
        return crypto;
    }
}
