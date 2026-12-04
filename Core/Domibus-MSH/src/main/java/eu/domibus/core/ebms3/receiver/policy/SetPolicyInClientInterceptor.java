package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileMetadata;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.receiver.interceptor.CheckEBMSHeaderInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.SOAPMessageBuilderInterceptor;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;

import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;

/**
 * @author Thomas Dussart
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service("setPolicyInInterceptorClient")
public class SetPolicyInClientInterceptor extends SetPolicyInInterceptor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SetPolicyInClientInterceptor.class);
    public static final ThreadLocal<String> RAW_MESSAGE_XML = new ThreadLocal<>();

    private final WSS4JInInterceptor wss4JInInterceptor;
    private final MessageSecurityPrevalidationInterceptor messageSecurityPrevalidationInterceptor;
    private final SoapUtil soapUtil;
    private final SecurityProfileHelper securityProfileHelper;
    private final SecurityProfileProviderImpl securityProfileProvider;
    private final DomibusPropertyProvider domibusPropertyProvider;
    private final VerifiedSecurityPartsValidator verifiedSecurityPartsValidator;

    public SetPolicyInClientInterceptor(WSS4JInInterceptor wss4JInInterceptor,
                                        MessageSecurityPrevalidationInterceptor messageSecurityPrevalidationInterceptor,
                                        SoapUtil soapUtil,
                                        SecurityProfileHelper securityProfileHelper,
                                        SecurityProfileProviderImpl securityProfileProvider,
                                        DomibusPropertyProvider domibusPropertyProvider,
                                        VerifiedSecurityPartsValidator verifiedSecurityPartsValidator) {
        this.wss4JInInterceptor = wss4JInInterceptor;
        this.messageSecurityPrevalidationInterceptor = messageSecurityPrevalidationInterceptor;
        this.soapUtil = soapUtil;
        this.securityProfileHelper = securityProfileHelper;
        this.securityProfileProvider = securityProfileProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.verifiedSecurityPartsValidator = verifiedSecurityPartsValidator;
    }

    @Override
    public void handleMessage(SoapMessage message) throws Fault {
        byte[] soapEnvelopeBytes = null;
        try {
            soapEnvelopeBytes = soapService.getSoapEnvelopeBytes(message);
        } catch (IOException e) {
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "Could not get Soap Envelope content");
        }

        // The envelope is parsed once, for everything that is read from it below.
        final Element soapEnvelope = parseSoapEnvelope(message, soapEnvelopeBytes);

        final boolean unsecuredErrorSignal = isUnsecuredErrorSignal(soapEnvelope);
        final SecurityProfileConfiguration securityProfileConfiguration = getSecurityProfileConfiguration(message, soapEnvelope, unsecuredErrorSignal);

        final Map<String, Object> incomingSecurityConfigurationAsMap;
        if (unsecuredErrorSignal) {
            // An ebMS error does not have to be signed: WSS4J is told to require no security of this response. After
            // WSS4J, the verified security parts validator confirms on the processed message that it has no verified
            // signature because it is an error and nothing else.
            LOG.debug("The response is an ebMS error without WS-Security: no security is required of it");
            incomingSecurityConfigurationAsMap = securityProfileHelper.getIncomingSecurityConfigurationForUnsecuredMessageAsMap();
        } else {
            boolean attachmentsPresent = soapUtil.attachmentExists(message);
            final boolean soapBodyEncryptionEnabled = securityProfileHelper.isSoapBodyEncryptionEnabled(securityProfileConfiguration.getEncryptionInEncryptionParts());
            boolean attachmentsOrSoapBodyPresent = attachmentsPresent || soapBodyEncryptionEnabled;
            incomingSecurityConfigurationAsMap = securityProfileHelper.getIncomingSecurityConfigurationAsMap(securityProfileConfiguration, attachmentsOrSoapBodyPresent);
        }
        LOG.debug("Using the security profile configuration for the incoming message [{}]", incomingSecurityConfigurationAsMap);
        for (Map.Entry<String, Object> entry : incomingSecurityConfigurationAsMap.entrySet()) {
            message.put(entry.getKey(), entry.getValue());
        }

        String pModeKeyContextProperty = (String) message.getExchange().get(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY);
        if (StringUtils.isBlank(pModeKeyContextProperty)) {
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0010, "PMode key context property is empty");
        }
        message.put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKeyContextProperty);

        message.getInterceptorChain().add(new CheckEBMSHeaderInterceptor());
        message.getInterceptorChain().add(new SOAPMessageBuilderInterceptor());
        message.getInterceptorChain().add(messageSecurityPrevalidationInterceptor);
        message.getInterceptorChain().add(wss4JInInterceptor);
        // The pre-validation reads the raw envelope and only rejects malformed messages early. The decision on what is
        // signed and encrypted is taken after WSS4J has run, on what it verified and decrypted.
        VerifiedSecurityPartsInterceptor verifiedSecurityPartsInterceptor = new VerifiedSecurityPartsInterceptor(verifiedSecurityPartsValidator, securityProfileConfiguration);
        message.getInterceptorChain().add(verifiedSecurityPartsInterceptor);

        try {
            saveRawMessageMessageContextIfPull(soapEnvelope, soapEnvelopeBytes);
        } catch (Exception e) {
            RAW_MESSAGE_XML.remove();
            LOG.warn("Could not determine whether the response is a Pull message or save its raw envelope content", e);
        }
    }

    /**
     * Parses the SOAP envelope of the response.
     * <p>
     * A response that cannot be read is not rejected here: the regular processing that follows reports it. The content
     * of the message is then left as it was for that processing.
     *
     * @param message           the inbound CXF SOAP message
     * @param soapEnvelopeBytes the serialized SOAP envelope
     * @return the SOAP envelope, or {@code null} when the response cannot be read
     */
    protected Element parseSoapEnvelope(SoapMessage message, byte[] soapEnvelopeBytes) {
        try {
            return soapService.getSoapEnvelope(message, soapEnvelopeBytes);
        } catch (EbMS3Exception | RuntimeException e) {
            LOG.warn("Could not read the SOAP envelope of the response: the regular security processing applies", e);
            // leave the message as it was, for the processing that follows
            message.removeContent(XMLStreamReader.class);
            message.setContent(InputStream.class, new ByteArrayInputStream(soapEnvelopeBytes));
            return null;
        }
    }

    /**
     * Tells whether the response is an ebMS error to which the other access point applied no WS-Security: it has no
     * security header and its ebMS header carries error signals only. An ebMS error does not have to be signed.
     * <p>
     * A response that could not be read, or whose ebMS or security header is not valid, is not such an error: it goes
     * through the regular processing, which requires the security the profile configures.
     *
     * @param soapEnvelope the SOAP envelope of the response; {@code null} when the response could not be read
     */
    protected boolean isUnsecuredErrorSignal(Element soapEnvelope) {
        if (soapEnvelope == null) {
            LOG.debug("The response could not be read: it is not accepted as an ebMS error without WS-Security");
            return false;
        }
        try {
            return soapService.isUnsecuredErrorSignal(soapEnvelope);
        } catch (EbMS3Exception | RuntimeException e) {
            LOG.debug("Could not tell whether the response is an ebMS error without WS-Security: the regular security processing applies", e);
            return false;
        }
    }

    /**
     * Returns the security profile configuration the response is processed with.
     *
     * @param soapEnvelope         the SOAP envelope of the response; {@code null} when the response could not be read
     * @param unsecuredErrorSignal whether the response is an ebMS error without WS-Security; it has no security header
     *                             to determine a security profile from, so the profile of the outgoing message is used
     */
    private SecurityProfileConfiguration getSecurityProfileConfiguration(SoapMessage message, Element soapEnvelope, boolean unsecuredErrorSignal) {
        final Boolean determineIncomingSecurityProfile = domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        if (BooleanUtils.isFalse(determineIncomingSecurityProfile) || unsecuredErrorSignal) {
            LOG.debug("Using the security profile configuration which was used for the outgoing message: determineIncomingSecurityProfile [{}], unsecuredErrorSignal [{}]", determineIncomingSecurityProfile, unsecuredErrorSignal);
            SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) message.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            if (securityProfileConfiguration == null) {
                LOG.error("No valid security configuration found");
                throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0010, "No valid security configuration found");
            }
            return securityProfileConfiguration;
        }

        //we determine the security profile from the incoming message because the outgoing and the incoming security profiles might be different eg outgoing can use ecdsa and incoming eddsa
        if (soapEnvelope == null) {
            LOG.error("Could not parse Soap Envelope: the security profile of the response cannot be determined");
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "Could not parse Soap Envelope");
        }
        SecurityProfile securityProfile = null;
        try {
            Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata = soapService.getMessageWithSecurityProfileMetadata(soapEnvelope);
            securityProfile = getSecurityProfile(ebms3MessagingWithSecurityProfileMetadata);
        } catch (Exception ex) {
            LOG.error("Could not parse Soap Envelope", ex);
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "Could not parse Soap Envelope");
        }

        if (securityProfile == null) {
            LOG.error("Security profile could not be found");
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0010, "No valid security configuration found");
        }

        final SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile.getCode());
        if (securityProfileConfiguration == null) {
            LOG.error("No security profile configuration found for security profile [{}]", securityProfile.getCode());
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0010, "No valid security configuration found");
        }
        return securityProfileConfiguration;
    }

    /**
     * Saves the raw SOAP envelope in the message context only for a successful Pull response.
     * An inbound client response containing a UserMessage is a Pull response, while a Push
     * response contains a SignalMessage (receipt or error). For non-Pull responses, and for a response that could not
     * be read, any value left in the current thread's raw-message context is removed to prevent stale data reuse.
     *
     * @param soapEnvelope      the SOAP envelope of the response; {@code null} when the response could not be read
     * @param soapEnvelopeBytes the serialized SOAP envelope
     * @throws EbMS3Exception if the ebMS messaging header cannot be parsed
     * @throws IOException    if the raw SOAP envelope cannot be saved
     */
    protected void saveRawMessageMessageContextIfPull(Element soapEnvelope, byte[] soapEnvelopeBytes) throws EbMS3Exception, IOException {
        if (soapEnvelope == null) {
            LOG.debug("The response could not be read: no raw envelope is kept for it");
            RAW_MESSAGE_XML.remove();
            return;
        }
        Ebms3MessagingWithSecurityProfileMetadata messagingWithSecurityProfileMetadata = soapService.getMessageWithSecurityProfileMetadata(soapEnvelope);
        if (messagingWithSecurityProfileMetadata != null
                && messagingWithSecurityProfileMetadata.getEbms3Messaging() != null
                && messagingWithSecurityProfileMetadata.getEbms3Messaging().getUserMessage() != null) {
            saveRawMessageMessageContext(soapEnvelopeBytes);
            return;
        }

        RAW_MESSAGE_XML.remove();
    }

    /**
     * The Raw Message Xml cannot be stored in the message like in {@link SetPolicyInServerInterceptor#saveRawMessageMessageContext(SoapMessage)}
     * Because the message is cleared after the run of the {@link org.apache.cxf.binding.soap.interceptor.SoapInterceptor}
     * <p>
     * We store it in {@link SetPolicyInClientInterceptor#RAW_MESSAGE_XML} because it will be read in the same thread.
     */
    protected void saveRawMessageMessageContext(byte[] soapEnvelopeBytes) throws IOException {
        String rawXMLMessage = IOUtils.toString(soapEnvelopeBytes, StandardCharsets.UTF_8.name());
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set(rawXMLMessage);
    }

    private SecurityProfile getSecurityProfile(Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata) {
        SecurityProfileMetadata securityProfileMetadata = ebms3MessagingWithSecurityProfileMetadata.getSecurityProfileMetadata();
        return securityProfileProvider.determineSecurityProfile(securityProfileMetadata);
    }


    protected void throwFault(SoapMessage message, ErrorCode.EbMS3ErrorCode ebMS3ErrorCode, String errorMessage) {
        setBindingOperation(message);
        String messageId = LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID);

        throw new Fault(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ebMS3ErrorCode)
                .message(errorMessage)
                .refToMessageId(StringUtils.isNotBlank(messageId) ? messageId : "unknown")
                .mshRole(MSHRole.SENDING)
                .build());
    }
}
