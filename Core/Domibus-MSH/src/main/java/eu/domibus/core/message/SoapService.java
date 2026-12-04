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

    boolean hasMessagingHeader(Element soapEnvelope);

    String getMessagingAsRAWXmlForLogging(final SoapMessage message) throws IOException, EbMS3Exception, TransformerException;

    Element getSoapEnvelope(SoapMessage message) throws IOException, EbMS3Exception;

    Element getSoapEnvelope(SoapMessage message, byte[] soapEnvelopeBytes) throws EbMS3Exception;

    byte [] getSoapEnvelopeBytes(SoapMessage message) throws IOException;

    boolean isSoapBodyEmptyOrNull(Element soapEnvelope);
}
