package eu.domibus.core.message;

import eu.domibus.api.ebms3.model.mf.Ebms3MessageFragmentType;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.common.ErrorResult;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.ebms3.EbMS3Exception;

import jakarta.xml.bind.JAXBException;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPMessage;
import javax.xml.transform.TransformerException;
import java.io.IOException;
import java.util.List;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
public interface UserMessageHandlerService {
    /**
     * Handles incoming UserMessages
     *
     * @param exchangeConfig
     * @param processingType
     * @param request
     * @param userMessage
     * @param ebms3MessageFragmentType
     * @param partInfoList
     * @param securityProfile the code of the security profile used to receive the message (used for the message log); {@code null} if no security profile is used
     * @return
     * @throws EbMS3Exception
     * @throws TransformerException
     * @throws IOException
     * @throws JAXBException
     * @throws SOAPException
     */
    SOAPMessage handleNewUserMessage(MessageExchangeConfiguration exchangeConfig, ProcessingType processingType, SOAPMessage request, UserMessage userMessage, Ebms3MessageFragmentType ebms3MessageFragmentType, List<PartInfo> partInfoList, String securityProfile) throws EbMS3Exception, TransformerException, IOException, JAXBException, SOAPException;

    /**
     * Handles incoming source messages for SplitAndJoin
     *
     * @param exchangeConfig
     * @param processingType
     * @param request
     * @param userMessage
     * @param partInfoList
     * @param securityProfile the code of the security profile used to receive the message (used for the message log); {@code null} if no security profile is used
     * @return
     * @throws EbMS3Exception
     * @throws TransformerException
     * @throws IOException
     * @throws JAXBException
     * @throws SOAPException
     */
    SOAPMessage handleNewSourceUserMessage(MessageExchangeConfiguration exchangeConfig, ProcessingType processingType, SOAPMessage request, UserMessage userMessage, List<PartInfo> partInfoList, String securityProfile) throws EbMS3Exception, TransformerException, IOException, JAXBException, SOAPException;

}
