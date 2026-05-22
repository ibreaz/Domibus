package eu.domibus.web.security;

import jakarta.xml.soap.*;
import org.apache.commons.io.IOUtils;
import org.apache.cxf.binding.soap.Soap12;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.saaj.SAAJUtils;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.apache.cxf.ws.security.SecurityConstants;
import org.apache.cxf.ws.security.wss4j.CXFCallbackLookup;
import org.apache.cxf.ws.security.wss4j.CXFRequestData;
import org.apache.wss4j.common.ConfigurationConstants;
import org.apache.wss4j.common.crypto.Crypto;
import org.apache.wss4j.common.util.KeyUtils;
import org.apache.wss4j.dom.WSDataRef;
import org.apache.wss4j.dom.WSDocInfo;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.processor.EncryptedKeyProcessor;
import org.apache.wss4j.dom.str.EncryptedKeySTRParser;
import org.apache.wss4j.dom.str.STRParser;
import org.apache.wss4j.dom.str.STRParserResult;
import org.apache.wss4j.dom.util.EncryptionUtils;
import org.apache.wss4j.dom.util.WSSecurityUtil;
import org.apache.xml.security.encryption.Serializer;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.OAEPParameterSpec;
import javax.security.auth.callback.CallbackHandler;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static eu.domibus.core.ebms3.receiver.interceptor.TrustSenderInterceptor.DECRYPT_FLAG;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class WSS4JInInterceptorTest {
    private static final String ELEMENT_ID = "ED-167642d3-6a1d-445f-9546-0b4a79cb4915";
    private static final String XMLENC_URI = "http://www.w3.org/2001/04/xmlenc#";

    @Mock
    private X509Certificate certificate;
    @Mock
    private PrivateKey privateKey;
    @Mock
    private Cipher mockCipher;


    /**
     * Given a C3 that receives a push message from C2, with security profiles enabled for RSA signing and encrypting
     * when the RSA-OAEP decryption is performed by WSS4J (WSS4JInInterceptor.handleMessage)
     * then the Cipher to perform this operation does a decryption, not an unwrapping
     * in order to be compatible with HSM LunaProvider (see WSS4J fork at https://ec.europa.eu/digital-building-blocks/code/scm/edelivery/domibus-custom-wss4j.git)
     */
    @Test
    @Disabled("EDELIVERY-16641")
    void testWss4jEncryptedKeyProcessorIsCustomized() throws Exception {
        //Given
        EncryptedKeyProcessor encryptedKeyProcessor = new EncryptedKeyProcessor();

        //initialize the xml element containing the EncryptedKey from a Soap message received by C3,
        //with RSA security profiles enabled, with signing and encryption
        SOAPMessage soapMessage = read("dataset/as4/SubmitMessageWithEncryptedKey.xml");
        SoapMessage csfSoapMessage = toSoapMessage(soapMessage);
        csfSoapMessage.put(DECRYPT_FLAG, true);
        Element elem = (Element) soapMessage
                .getSOAPHeader()
                .getElementsByTagNameNS(XMLENC_URI, "EncryptedKey")
                .item(0);

        //initialize the request context data as it would be initialized by WSS4JInInterceptor
        RequestData reqData = new CXFRequestData();
        reqData.setWssConfig((WSSConfig)csfSoapMessage.getContextualProperty(WSSConfig.class.getName()));
        reqData.setMsgContext(csfSoapMessage);
        reqData.setActor((String) csfSoapMessage.getContextualProperty(SecurityConstants.ACTOR));

        Element securityHeader =
                WSSecurityUtil.getSecurityHeader(soapMessage.getSOAPHeader(), null, true);
        WSDocInfo wsDocInfo = new WSDocInfo(securityHeader.getOwnerDocument());

        wsDocInfo.setCrypto(reqData.getSigVerCrypto());
        wsDocInfo.setSecurityHeader(securityHeader);
        Element soapBody = SAAJUtils.getBody(soapMessage);
        wsDocInfo.setCallbackLookup(new CXFCallbackLookup(soapBody.getOwnerDocument(), soapBody));
        reqData.setWsDocInfo(wsDocInfo);
        Crypto crypto = mock(Crypto.class);
        when(crypto.getPrivateKey(any(X509Certificate.class), any(CallbackHandler.class))).thenReturn(privateKey);
        reqData.setDecCrypto(crypto);
        CallbackHandler callbackHandler = mock(CallbackHandler.class);
        reqData.setCallbackHandler(callbackHandler);

        //mock the components involved in the decryption
        try (
                MockedConstruction<EncryptedKeySTRParser> strParserMockedConstruction = Mockito.mockConstruction(EncryptedKeySTRParser.class, (mock, context) -> {
                    STRParserResult parserResult = mock(STRParserResult.class);
                    when(mock.parseSecurityTokenReference(any())).thenReturn(parserResult);
                    when(parserResult.getCertificates()).thenReturn(new X509Certificate[]{certificate});
                    when(parserResult.getPublicKey()).thenReturn(null);
                    when(parserResult.getCertificatesReferenceType()).thenReturn(STRParser.REFERENCE_TYPE.ISSUER_SERIAL);
                });
             MockedStatic<KeyUtils> mockedKeyUtils = mockStatic(KeyUtils.class);
             MockedStatic<EncryptionUtils> mockedEncryptionUtils = mockStatic(EncryptionUtils.class)
        ) {

            mockedKeyUtils.when(() -> KeyUtils.getCipherInstance(
                    eq("http://www.w3.org/2009/xmlenc11#rsa-oaep"),
                    any()
            )).thenReturn(mockCipher);
            when(mockCipher.doFinal(any())).thenReturn(new byte[] {1, 2, 3});
            mockedEncryptionUtils.when(() -> EncryptionUtils.getCipherValueFromEncryptedData(any()))
                            .thenReturn(mock(Element.class));
            mockedEncryptionUtils.when(() -> EncryptionUtils.decryptEncryptedData(
                    any(Document.class),
                    eq(ELEMENT_ID),
                    any(Element.class),
                    any(SecretKey.class),
                    eq("http://www.w3.org/2009/xmlenc11#aes128-gcm"),
                    any(CallbackHandler.class),
                    any(Serializer.class))
            ).thenReturn(mock(WSDataRef.class));
            NodeList encryptedData = soapMessage.getSOAPHeader().getElementsByTagNameNS(XMLENC_URI, "EncryptedData");
            mockedEncryptionUtils.when(() -> EncryptionUtils.findEncryptedDataElement(
                    any(WSDocInfo.class), eq(ELEMENT_ID))
            ).thenReturn(encryptedData.item(0));

            //When
            encryptedKeyProcessor.handleToken(elem, reqData);

            //Then
            verify(mockCipher, atLeastOnce().description("""
                    For RSA-OAEP the cipher should be initialized in DECRYPT_MODE.
                    Check that the WSS4J library used is the one customized for Domibus with HSM
                    """))
                    .init(eq(Cipher.DECRYPT_MODE), eq(privateKey), any(OAEPParameterSpec.class));
            verify(mockCipher, atLeastOnce().description("""
                    For RSA-OAEP the key should be obtained using the doFinal method.
                    Check that the WSS4J library used is the one customized for Domibus with HSM
                    """))
                    .doFinal(any());
        }
    }


    private SOAPMessage read(String xmlFilePath) throws SOAPException, IOException {
        String xml = IOUtils.toString(getClass().getClassLoader().getResourceAsStream(xmlFilePath), UTF_8);
        MessageFactory factory = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL);
        return factory.createMessage(new MimeHeaders(), new ByteArrayInputStream(xml.getBytes(UTF_8)));
    }

    private SoapMessage toSoapMessage(SOAPMessage soapMessage) throws Exception {
        MessageImpl message = new MessageImpl();
        SoapMessage soapMsg = new SoapMessage(message);
        soapMsg.setVersion(Soap12.getInstance());

        ExchangeImpl exchange = new ExchangeImpl();
        exchange.setInMessage(soapMsg);
        soapMsg.setExchange(exchange);

        soapMsg.setContent(SOAPMessage.class, soapMessage);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        soapMessage.writeTo(baos);
        soapMsg.setContent(InputStream.class, new ByteArrayInputStream(baos.toByteArray()));

        Map<String, List<String>> headers = new HashMap<>();
        headers.put("Content-Type", Collections.singletonList("application/soap+xml; charset=utf-8"));
        soapMsg.put(Message.PROTOCOL_HEADERS, headers);
        soapMsg.put(ConfigurationConstants.ACTION, "Signature Encryption");
        return soapMsg;
    }
}
