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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA;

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

    public SetPolicyInClientInterceptor(WSS4JInInterceptor wss4JInInterceptor,
                                        MessageSecurityPrevalidationInterceptor messageSecurityPrevalidationInterceptor,
                                        SoapUtil soapUtil,
                                        SecurityProfileHelper securityProfileHelper,
                                        SecurityProfileProviderImpl securityProfileProvider,
                                        DomibusPropertyProvider domibusPropertyProvider) {
        this.wss4JInInterceptor = wss4JInInterceptor;
        this.messageSecurityPrevalidationInterceptor = messageSecurityPrevalidationInterceptor;
        this.soapUtil = soapUtil;
        this.securityProfileHelper = securityProfileHelper;
        this.securityProfileProvider = securityProfileProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    @Override
    public void handleMessage(SoapMessage message) throws Fault {
        RAW_MESSAGE_XML.remove();

        byte[] soapEnvelopeBytes = null;
        try {
            soapEnvelopeBytes = soapService.getSoapEnvelopeBytes(message);
        } catch (IOException e) {
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "Could not get Soap Envelope content", e);
            return;
        }

        final Ebms3MessagingWithSecurityProfileMetadata responseMetadata = extractResponseMetadataIfPresent(message, soapEnvelopeBytes);
        if (responseMetadata != null) {
            message.put(MESSAGING_WITH_SECURITY_PROFILE_METADATA, responseMetadata);
        }
        final SecurityProfileConfiguration securityProfileConfiguration = getSecurityProfileConfiguration(message, responseMetadata);
        message.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, securityProfileConfiguration);

        boolean attachmentsPresent = soapUtil.attachmentExists(message);
        final boolean soapBodyEncryptionEnabled = securityProfileHelper.isSoapBodyEncryptionEnabled(securityProfileConfiguration.getEncryptionInEncryptionParts());
        boolean attachmentsOrSoapBodyPresent = attachmentsPresent || soapBodyEncryptionEnabled;

        final Map<String, Object> incomingSecurityConfigurationAsMap = securityProfileHelper.getIncomingSecurityConfigurationAsMap(securityProfileConfiguration, attachmentsOrSoapBodyPresent);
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

        try {
            saveRawMessageMessageContextIfPull(responseMetadata, soapEnvelopeBytes);
        } catch (Exception e) {
            RAW_MESSAGE_XML.remove();
            LOG.warn("Could not determine whether the response is a Pull message or save its raw envelope content", e);
        }
    }

    private SecurityProfileConfiguration getSecurityProfileConfiguration(SoapMessage message, Ebms3MessagingWithSecurityProfileMetadata responseMetadata) {
        final boolean pullUserMessageResponse = isPullUserMessageResponse(responseMetadata);
        final Boolean determineIncomingSecurityProfile = domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        if (!pullUserMessageResponse && (BooleanUtils.isNotTrue(determineIncomingSecurityProfile) || responseMetadata == null)) {
            LOG.debug("Determining the incoming security profile is disabled or no ebMS header is present, using the security profile configuration which was used for the outgoing message");
            SecurityProfileConfiguration securityProfileConfiguration = (SecurityProfileConfiguration) message.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            if (securityProfileConfiguration == null) {
                LOG.error("No valid security configuration found");
                throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0010, "No valid security configuration found");
            }
            return securityProfileConfiguration;
        }

        // A Pull UserMessage response is addressed to the initiator rather than the PullRequest responder,
        // and when incoming profile detection is enabled a SignalMessage response may also use a different profile.
        final SecurityProfile securityProfile = getSecurityProfile(responseMetadata);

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
     * response contains a SignalMessage (receipt or error). For non-Pull responses, any value
     * left in the current thread's raw-message context is removed to prevent stale data reuse.
     *
     * @param messagingWithSecurityProfileMetadata metadata extracted before security processing
     * @param soapEnvelopeBytes the serialized SOAP envelope
     * @throws IOException    if the raw SOAP envelope cannot be saved
     */
    protected void saveRawMessageMessageContextIfPull(Ebms3MessagingWithSecurityProfileMetadata messagingWithSecurityProfileMetadata, byte[] soapEnvelopeBytes) throws IOException {
        if (isPullUserMessageResponse(messagingWithSecurityProfileMetadata)) {
            saveRawMessageMessageContext(soapEnvelopeBytes);
            return;
        }

        RAW_MESSAGE_XML.remove();
    }

    private boolean isPullUserMessageResponse(Ebms3MessagingWithSecurityProfileMetadata messagingWithSecurityProfileMetadata) {
        return messagingWithSecurityProfileMetadata != null
                && messagingWithSecurityProfileMetadata.getEbms3Messaging() != null
                && messagingWithSecurityProfileMetadata.getEbms3Messaging().getUserMessage() != null;
    }

    private Ebms3MessagingWithSecurityProfileMetadata extractResponseMetadataIfPresent(SoapMessage message, byte[] soapEnvelopeBytes) {
        try {
            Element soapEnvelopeElement = soapService.getSoapEnvelope(message, soapEnvelopeBytes);
            if (!soapService.hasMessagingHeader(soapEnvelopeElement)) {
                return null;
            }
            return soapService.getMessageWithSecurityProfileMetadata(soapEnvelopeElement);
        } catch (EbMS3Exception | RuntimeException ex) {
            throwFault(message, ErrorCode.EbMS3ErrorCode.EBMS_0009, "Could not parse Soap Envelope", ex);
            return null;
        }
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
        throwFault(message, ebMS3ErrorCode, errorMessage, null);
    }

    protected void throwFault(SoapMessage message, ErrorCode.EbMS3ErrorCode ebMS3ErrorCode, String errorMessage, Throwable cause) {
        setBindingOperation(message);
        String messageId = LOG.getMDC(DomibusLogger.MDC_MESSAGE_ID);

        throw new Fault(EbMS3ExceptionBuilder.getInstance()
                .ebMS3ErrorCode(ebMS3ErrorCode)
                .message(errorMessage)
                .refToMessageId(StringUtils.isNotBlank(messageId) ? messageId : "unknown")
                .cause(cause)
                .mshRole(MSHRole.SENDING)
                .build());
    }
}
