package eu.domibus.core.plugin.handler;

import com.github.tomakehurst.wiremock.extension.ResponseDefinitionTransformerV2;
import com.github.tomakehurst.wiremock.http.ResponseDefinition;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import eu.domibus.api.ebms3.model.ObjectFactory;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.multitenancy.ExecutorWaitPolicy;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.common.model.configuration.ReplyPattern;
import eu.domibus.core.message.receipt.AS4ReceiptService;
import eu.domibus.core.util.MessageUtil;
import jakarta.xml.soap.MimeHeaders;
import jakarta.xml.soap.SOAPMessage;
import org.apache.wss4j.common.WSEncryptionPart;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.message.WSSecHeader;
import org.apache.wss4j.dom.message.WSSecSignature;
import org.springframework.security.core.Authentication;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;

/** Generates and signs a receiver's receipt from the actual multipart SOAP request. */
class SignedAs4ReceiptTransformer implements ResponseDefinitionTransformerV2 {

    static final String NAME = "signed-as4-receipt";

    private final AS4ReceiptService receiptService;
    private final MessageUtil messageUtil;
    private final XMLUtil xmlUtil;
    private final DomibusTaskExecutor domainTaskExecutor;
    private final Domain receiverDomain;
    private final Authentication authentication;
    private final Crypto signingCrypto;
    private final String signingAlias;
    private final String signingPassword;

    SignedAs4ReceiptTransformer(AS4ReceiptService receiptService, MessageUtil messageUtil, XMLUtil xmlUtil,
                               DomibusTaskExecutor domainTaskExecutor, Domain receiverDomain, Authentication authentication,
                               Crypto signingCrypto, String signingAlias, String signingPassword) {
        this.receiptService = receiptService;
        this.messageUtil = messageUtil;
        this.xmlUtil = xmlUtil;
        this.domainTaskExecutor = domainTaskExecutor;
        this.receiverDomain = receiverDomain;
        this.authentication = authentication;
        this.signingCrypto = signingCrypto;
        this.signingAlias = signingAlias;
        this.signingPassword = signingPassword;
    }

    @Override
    public ResponseDefinition transform(ServeEvent serveEvent) {
        return domainTaskExecutor.submitCallable(() -> createResponse(serveEvent), receiverDomain, authentication,
                ExecutorWaitPolicy.WAIT, 30L, TimeUnit.SECONDS, null);
    }

    private ResponseDefinition createResponse(ServeEvent serveEvent) throws Exception {
        MimeHeaders headers = new MimeHeaders();
        headers.addHeader("Content-Type", serveEvent.getRequest().getHeader("Content-Type"));
        SOAPMessage request = xmlUtil.getMessageFactorySoap12().createMessage(headers,
                new ByteArrayInputStream(serveEvent.getRequest().getBody()));

        // Receipt generation only needs the inbound message ID; this metadata is never persisted.
        UserMessage receiptReference = new UserMessage();
        receiptReference.setMessageId(messageUtil.getMessagingWithDom(request).getUserMessage().getMessageInfo().getMessageId());
        SOAPMessage response = receiptService.generateReceipt(request, receiptReference, ReplyPattern.RESPONSE, true, false, false);

        WSSecHeader securityHeader = new WSSecHeader(response.getSOAPPart());
        securityHeader.insertSecurityHeader();
        WSSecSignature signature = new WSSecSignature(securityHeader);
        signature.setUserInfo(signingAlias, signingPassword);
        signature.setKeyIdentifierType(WSConstants.ISSUER_SERIAL);
        signature.setSignatureAlgorithm(WSConstants.RSA_SHA256);
        signature.setDigestAlgo(WSConstants.SHA256);
        signature.getParts().add(new WSEncryptionPart(ObjectFactory._Messaging_QNAME.getLocalPart(),
                ObjectFactory._Messaging_QNAME.getNamespaceURI(), "Element"));
        signature.getParts().add(new WSEncryptionPart("Body", response.getSOAPBody().getNamespaceURI(), "Element"));
        signature.build(signingCrypto);
        response.saveChanges();

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        response.writeTo(body);
        return aResponse().withStatus(200).withHeader("Content-Type", "application/soap+xml")
                .withBody(body.toByteArray()).build();
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public boolean applyGlobally() {
        return false;
    }
}
