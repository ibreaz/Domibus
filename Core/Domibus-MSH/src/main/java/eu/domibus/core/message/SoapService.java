package eu.domibus.core.message;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.core.ebms3.EbMS3Exception;
import org.apache.cxf.binding.soap.SoapMessage;

import jakarta.xml.bind.JAXBException;
import org.w3c.dom.Element;

import javax.xml.transform.TransformerException;
import java.io.IOException;

/**
 * @author Thomas Dussart
 * @since 3.3
 */

public interface SoapService {

    Ebms3MessagingWithSecurityProfileMetadata getMessageWithSecurityProfileMetadata(final Element soapEnvelope) throws EbMS3Exception;

    String getMessagingAsRAWXmlForLogging(final SoapMessage message) throws IOException, EbMS3Exception, TransformerException;

    Element getSoapEnvelope(SoapMessage message) throws IOException, EbMS3Exception;

    Element getSoapEnvelope(SoapMessage message, byte[] soapEnvelopeBytes) throws EbMS3Exception;

    byte [] getSoapEnvelopeBytes(SoapMessage message) throws IOException;

    boolean isSoapBodyEmptyOrNull(Element soapEnvelope);

    /**
     * Tells whether the SOAP envelope is an ebMS error to which no WS-Security was applied: it has no security header
     * addressed to this access point and its ebMS header carries error signals only.
     *
     * @param soapEnvelope the SOAP envelope element
     * @return {@code true} when the envelope is an ebMS error without WS-Security
     * @throws EbMS3Exception when the ebMS header or the security header of the envelope is not valid
     */
    boolean isUnsecuredErrorSignal(Element soapEnvelope) throws EbMS3Exception;
}
