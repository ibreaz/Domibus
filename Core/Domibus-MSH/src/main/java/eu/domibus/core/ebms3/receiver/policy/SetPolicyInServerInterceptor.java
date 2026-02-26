package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.ProcessingType;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.*;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.ebms3.model.Ebms3UserMessage;
import eu.domibus.common.ErrorCode;
import eu.domibus.core.crypto.SecurityProfileHelper;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.interceptor.CheckEBMSHeaderInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.HeaderLoggingInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.SOAPMessageBuilderInterceptor;
import eu.domibus.core.ebms3.receiver.leg.LegConfigurationExtractor;
import eu.domibus.core.ebms3.receiver.leg.ServerInMessageLegConfigurationFactory;
import eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider;
import eu.domibus.core.ebms3.sender.interceptor.CxfInterceptorsConfiguration;
import eu.domibus.core.message.SoapEnvelopeValidator;
import eu.domibus.core.message.TestMessageValidator;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.UserMessageErrorCreator;
import eu.domibus.core.message.MessageExchangeConfiguration;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.util.SoapUtil;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.neethi.builders.converters.ConverterException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.w3c.dom.Element;

import javax.xml.transform.TransformerException;
import java.lang.reflect.Method;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.w3c.dom.NodeList;

import static eu.domibus.api.exceptions.DomibusCoreErrorCode.DOM_006;
import static eu.domibus.messaging.MessageConstants.RAW_MESSAGE_XML;


/**
 * @author Thomas Dussart
 * @author Cosmin Baciu
 * @since 4.1
 */
@Service
public class SetPolicyInServerInterceptor extends SetPolicyInInterceptor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SetPolicyInServerInterceptor.class);


    protected final ServerInMessageLegConfigurationFactory serverInMessageLegConfigurationFactory;
    protected final TestMessageValidator testMessageValidator;
    protected final Ebms3Converter ebms3Converter;
    private final HeaderLoggingInterceptor headerLoggingInterceptor;
    protected final UserMessageErrorCreator userMessageErrorCreator;
    protected final SecurityProfileProviderImpl securityProfileProvider;
    protected final DomibusPropertyProvider domibusPropertyProvider;
    protected final DomainContextProvider domainContextProvider;
    protected final SecurityProfileHelper securityProfileHelper;
    protected final WSS4JInInterceptor wss4JInInterceptor;
    protected final SoapUtil soapUtil;
    protected final SoapEnvelopeValidator soapEnvelopeValidator;
    protected final SignaturePartsValidator signaturePartsValidator;
    protected final EncryptionPartsValidator encryptionPartsValidator;

    @Autowired(required = false)
    protected PModeProvider pModeProvider;

    @Autowired(required = false)
    protected UserMessageDao userMessageDao;

    public SetPolicyInServerInterceptor(ServerInMessageLegConfigurationFactory serverInMessageLegConfigurationFactory,
                                        TestMessageValidator testMessageValidator, Ebms3Converter ebms3Converter,
                                        UserMessageErrorCreator userMessageErrorCreator, SecurityProfileProviderImpl securityProfileProvider,
                                        DomibusPropertyProvider domibusPropertyProvider, DomainContextProvider domainContextProvider,
                                        SecurityProfileHelper securityProfileHelper,
                                        HeaderLoggingInterceptor headerLoggingInterceptor,
                                        @Qualifier(CxfInterceptorsConfiguration.WSS4J_IN_INTERCEPTOR)
                                        WSS4JInInterceptor wss4JInInterceptor,
                                        SoapUtil soapUtil,
                                        SoapEnvelopeValidator soapEnvelopeValidator,
                                        SignaturePartsValidator signaturePartsValidator,
                                        EncryptionPartsValidator encryptionPartsValidator) {
        this.serverInMessageLegConfigurationFactory = serverInMessageLegConfigurationFactory;
        this.testMessageValidator = testMessageValidator;
        this.ebms3Converter = ebms3Converter;
        this.headerLoggingInterceptor = headerLoggingInterceptor;
        this.userMessageErrorCreator = userMessageErrorCreator;
        this.securityProfileProvider = securityProfileProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.securityProfileHelper = securityProfileHelper;
        this.wss4JInInterceptor = wss4JInInterceptor;
        this.soapUtil = soapUtil;
        this.soapEnvelopeValidator = soapEnvelopeValidator;
        this.signaturePartsValidator = signaturePartsValidator;
        this.encryptionPartsValidator = encryptionPartsValidator;
    }

    @Override
    public void handleMessage(SoapMessage message) throws Fault {
        SecurityProfile securityProfile = null;
        String messageId = null;
        Ebms3Messaging ebms3Messaging = null;

        try {
            // Read debug properties: message id and MSH role
            String testMessageId = null;
            String testMSHRoleProp = null;
            try {
                testMessageId = domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_DEBUG_TEST_MESSAGE_ID);
            } catch (Exception ignore) {
                // ignore and keep null
            }
            try {
                testMSHRoleProp = domibusPropertyProvider.getProperty(DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_DEBUG_TEST_MSH_ROLE);
            } catch (Exception ignore) {
                // ignore and keep null
            }
            MSHRole testMSHRole = MSHRole.RECEIVING;
            if (StringUtils.isNotBlank(testMSHRoleProp)) {
                try {
                    testMSHRole = MSHRole.valueOf(testMSHRoleProp.trim().toUpperCase());
                } catch (IllegalArgumentException iae) {
                    LOG.debug("Invalid value [{}] for property [{}]; defaulting to RECEIVING.", testMSHRoleProp, DomibusPropertyMetadataManagerSPI.DOMIBUS_MSH_DEBUG_TEST_MSH_ROLE);
                    testMSHRole = MSHRole.RECEIVING;
                }
            }

            // If a test message id is configured, try to determine the security profile from its leg configuration (debug override)
            SecurityProfile debugSecurityProfileOverride = null;
            SecurityProfileMetadata securityProfileMetadataOverride = null;
            if (StringUtils.isNotBlank(testMessageId)) {
                try {
                    if (userMessageDao != null && pModeProvider != null) {
                        final UserMessage um = userMessageDao.findByMessageId(testMessageId, testMSHRole);
                        if (um != null) {
                            MessageExchangeConfiguration exchangeConfig = null;
                            try {
                                exchangeConfig = pModeProvider.findUserMessageExchangeContext(um, testMSHRole, ProcessingType.PUSH);
                            } catch (Exception exPush) {
                                LOG.debug("Could not resolve MessageExchangeConfiguration for [{}] as PUSH; trying PULL.", testMessageId);
                                try {
                                    exchangeConfig = pModeProvider.findUserMessageExchangeContext(um, testMSHRole, ProcessingType.PULL);
                                } catch (Exception exPull) {
                                    LOG.debug("Could not resolve MessageExchangeConfiguration for [{}] as PULL either.", testMessageId);
                                }
                            }
                            if (exchangeConfig != null && StringUtils.isNotBlank(exchangeConfig.getLeg())) {
                                final eu.domibus.common.model.configuration.LegConfiguration legCfg = pModeProvider.getLegConfigurationByName(exchangeConfig.getLeg());
                                if (legCfg != null && legCfg.getSecurity() != null && StringUtils.isNotBlank(legCfg.getSecurity().getSecurityProfile())) {
                                    final String legProfileCode = legCfg.getSecurity().getSecurityProfile();
                                    try {
                                        debugSecurityProfileOverride = securityProfileProvider.getSecurityProfileWithRSAAsDefault(legProfileCode);
                                        if (debugSecurityProfileOverride != null) {
                                            LOG.debug("Using debug security profile override [{}] derived from leg [{}] for test message [{}] and role [{}]", legProfileCode, legCfg.getName(), testMessageId, testMSHRole);
                                        } else {
                                            LOG.debug("Could not map leg security profile code [{}] to a configured SecurityProfile.", legProfileCode);
                                        }
                                    } catch (Exception exProf) {
                                        LOG.debug("Exception while resolving SecurityProfile for code [{}] (test message [{}]).", legProfileCode, testMessageId, exProf);
                                    }
                                } else {
                                    LOG.debug("No security profile configured on leg [{}] for test message [{}].", exchangeConfig.getLeg(), testMessageId);
                                }
                            } else {
                                LOG.debug("Could not resolve leg configuration name for test message [{}].", testMessageId);
                            }
                        } else {
                            LOG.debug("Test message with id [{}] not found; will fall back to extractor.", testMessageId);
                        }
                    } else {
                        LOG.debug("PModeProvider/UserMessageDao not available — will not use testMessageId override.");
                    }
                } catch (Exception ex) {
                    LOG.debug("Exception while trying to determine debug security profile override for [{}].", testMessageId, ex);
                }

                securityProfileMetadataOverride = new SecurityProfileMetadata();
                securityProfileMetadataOverride.setSignatureAlgorithm("http://www.w3.org/2001/04/xmldsig-more#rsa-sha256");
                securityProfileMetadataOverride.setEncryptionKeyTransportAlgorithm("http://www.w3.org/2009/xmlenc11#rsa-oaep");
                securityProfileMetadataOverride.setEncryptionMGFAlgorithm("http://www.w3.org/2009/xmlenc11#mgf1sha256");
                securityProfileMetadataOverride.setEncryptionDigestAlgorithm("http://www.w3.org/2001/04/xmlenc#sha256");
            }


            final Element soapEnvelopeElement = soapService.getSoapEnvelope(message);

            // Diagnostic logging for XML DSig provider and transforms, to verify Exclusive C14N availability
            // Expected correct path: Apache Santuario (org.apache.xml.security) registered and providing
            // TransformService for Exclusive C14N; commonly either the provider name is "ApacheXMLDSig",
            // or the default XMLDSig RI (org.apache.jcp.xml.dsig.internal.dom.XMLDSigRI) uses Santuario-registered
            // TransformService implementations. In both cases, Exclusive C14N should resolve successfully.
            try {
                // Try Jakarta first, then fallback to javax for environments that still use it
                Class<?> xmlSigFactoryClazz;
                try {
                    xmlSigFactoryClazz = Class.forName("jakarta.xml.crypto.dsig.XMLSignatureFactory");
                } catch (ClassNotFoundException e) {
                    xmlSigFactoryClazz = Class.forName("javax.xml.crypto.dsig.XMLSignatureFactory");
                }
                Object sigFactory = null;
                try {
                    // Preferred: specify Apache Santuario provider by name
                    Method getInstanceWithProviderName = xmlSigFactoryClazz.getMethod("getInstance", String.class, String.class);
                    sigFactory = getInstanceWithProviderName.invoke(null, "DOM", "ApacheXMLDSig");
                } catch (NoSuchMethodException nsmeName) {
                    try {
                        // Alternative: specify provider instance if API does not expose provider-name overload
                        java.security.Provider santuarioProvider = java.security.Security.getProvider("ApacheXMLDSig");
                        if (santuarioProvider != null) {
                            Method getInstanceWithProvider = xmlSigFactoryClazz.getMethod("getInstance", String.class, java.security.Provider.class);
                            sigFactory = getInstanceWithProvider.invoke(null, "DOM", santuarioProvider);
                        }
                    } catch (NoSuchMethodException ignore) {
                        // ignore and fallback below
                    }
                }
                if (sigFactory == null) {
                    // Fallback to default provider resolution to maintain backward compatibility
                    Method getInstanceDefault = xmlSigFactoryClazz.getMethod("getInstance", String.class);
                    sigFactory = getInstanceDefault.invoke(null, "DOM");
                }
                Method getProviderMethod = null;
                try {
                    getProviderMethod = xmlSigFactoryClazz.getMethod("getProvider");
                } catch (NoSuchMethodException nsme) {
                    // Some implementations might not expose provider; ignore
                }
                Object dsigProvider = null;
                if (getProviderMethod != null) {
                    dsigProvider = getProviderMethod.invoke(sigFactory);
                }
                // First get it and then print it so it is visible in both INFO and DEBUG logs
                LOG.info("XMLSignatureFactory[DOM] provider: {}", dsigProvider);
                LOG.debug("XMLSignatureFactory[DOM] provider (class): {}", (dsigProvider != null ? dsigProvider.getClass().getName() : "null"));

                // Inspect ds:Signature/ds:Reference/ds:Transforms/ds:Transform Algorithm values and log chosen TransformService
                final String DS_NS = "http://www.w3.org/2000/09/xmldsig#";
                NodeList signatureNodes = soapEnvelopeElement.getElementsByTagNameNS(DS_NS, "Signature");
                if (signatureNodes != null && signatureNodes.getLength() > 0) {
                    Element sigEl = (Element) signatureNodes.item(0);
                    // Log SignedInfo CanonicalizationMethod as well
                    NodeList c14nNodes = sigEl.getElementsByTagNameNS(DS_NS, "CanonicalizationMethod");
                    if (c14nNodes != null && c14nNodes.getLength() > 0) {
                        Element c14nEl = (Element) c14nNodes.item(0);
                        String c14nAlg = c14nEl.getAttribute("Algorithm");
                        LOG.info("ds:SignedInfo CanonicalizationMethod Algorithm: {}", c14nAlg);
                    }

                    NodeList refNodes = sigEl.getElementsByTagNameNS(DS_NS, "Reference");
                    for (int i = 0; refNodes != null && i < refNodes.getLength(); i++) {
                        Element refEl = (Element) refNodes.item(i);
                        String refUri = refEl.getAttribute("URI");
                        NodeList trNodes = refEl.getElementsByTagNameNS(DS_NS, "Transform");
                        for (int j = 0; trNodes != null && j < trNodes.getLength(); j++) {
                            Element trEl = (Element) trNodes.item(j);
                            String alg = trEl.getAttribute("Algorithm");
                            try {
                                // Resolve TransformService via reflection (jakarta or javax)
                                Class<?> transformServiceClazz;
                                try {
                                    transformServiceClazz = Class.forName("jakarta.xml.crypto.dsig.TransformService");
                                } catch (ClassNotFoundException e) {
                                    transformServiceClazz = Class.forName("javax.xml.crypto.dsig.TransformService");
                                }
                                Object ts = null;
                                try {
                                    // Prefer provider-name specific overload
                                    Method tsGetInstanceProvName = transformServiceClazz.getMethod("getInstance", String.class, String.class, String.class);
                                    ts = tsGetInstanceProvName.invoke(null, alg, "DOM", "ApacheXMLDSig");
                                } catch (NoSuchMethodException nsmeTs1) {
                                    try {
                                        // Try provider-instance overload
                                        java.security.Provider santuarioProvider = java.security.Security.getProvider("ApacheXMLDSig");
                                        if (santuarioProvider != null) {
                                            Method tsGetInstanceProv = transformServiceClazz.getMethod("getInstance", String.class, String.class, java.security.Provider.class);
                                            ts = tsGetInstanceProv.invoke(null, alg, "DOM", santuarioProvider);
                                        }
                                    } catch (NoSuchMethodException ignoreTs) {
                                        // ignore and fallback below
                                    }
                                }
                                if (ts == null) {
                                    // Fallback to default two-arg overload
                                    Method tsGetInstance = transformServiceClazz.getMethod("getInstance", String.class, String.class);
                                    ts = tsGetInstance.invoke(null, alg, "DOM");
                                }
                                String tsClassName = (ts != null ? ts.getClass().getName() : "null");
                                Object tsp = null;
                                try {
                                    Method tsGetProvider = transformServiceClazz.getMethod("getProvider");
                                    tsp = tsGetProvider.invoke(ts);
                                } catch (NoSuchMethodException nsme) {
                                    // provider method might not exist; ignore
                                }
                                String tspName = null;
                                String tspClass = null;
                                if (tsp != null) {
                                    try {
                                        Method nameM = tsp.getClass().getMethod("getName");
                                        Object name = nameM.invoke(tsp);
                                        tspName = (name != null ? name.toString() : null);
                                    } catch (Exception ignore) { /* ignore */ }
                                    tspClass = tsp.getClass().getName();
                                }
                                LOG.info("Resolved TransformService for ds:Reference[URI={}] Algorithm [{}] to impl [{}] by provider [{}]",
                                        refUri, alg, tsClassName, (tspName != null ? tspName : "null"));
                                LOG.debug("TransformService provider class for [{}]: {}", alg, (tspClass != null ? tspClass : "null"));
                                if ("http://www.w3.org/2001/10/xml-exc-c14n#".equals(alg) ||
                                        "http://www.w3.org/2001/10/xml-exc-c14n#WithComments".equals(alg)) {
                                    LOG.info("Exclusive C14N Transform is INITIALIZED and available for Algorithm [{}]", alg);
                                }
                            } catch (Exception tsEx) {
                                LOG.warn("Could not resolve TransformService for ds:Reference[URI={}] Algorithm [{}]. Exclusive C14N may NOT be initialized.", refUri, alg, tsEx);
                            }
                        }
                    }
                } else {
                    LOG.debug("No ds:Signature element found when attempting to log TransformServices.");
                }
            } catch (Throwable diagEx) {
                LOG.debug("XML DSig provider/transform diagnostic logging encountered an exception (non-fatal):", diagEx);
            }

            Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata = soapService.getMessageWithSecurityProfileMetadata(soapEnvelopeElement);
            ebms3Messaging = ebms3MessagingWithSecurityProfileMetadata.getEbms3Messaging();
            messageId = getMessageId(ebms3Messaging);
            if (messageId != null) {
                LOG.putMDC(DomibusLogger.MDC_MESSAGE_ID, messageId);
            }
            if (securityProfileMetadataOverride != null) {
                ebms3MessagingWithSecurityProfileMetadata.setSecurityProfileMetadata(securityProfileMetadataOverride);
            }

            //validate Soap Body
            soapEnvelopeValidator.validateIfSoapBodyIsEmpty(soapEnvelopeElement, ebms3Messaging != null ? messageId : "unknown");

            message.getExchange().put(MessageConstants.EMBS3_MESSAGING_OBJECT, ebms3Messaging);
            message.put(DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA, ebms3MessagingWithSecurityProfileMetadata);
            message.put(DispatchClientDefaultProvider.MESSAGING_KEY_CONTEXT_PROPERTY, ebms3Messaging);
            LegConfigurationExtractor legConfigurationExtractor = serverInMessageLegConfigurationFactory.getConfigurationExtractor(message, ebms3Messaging);
            if (legConfigurationExtractor == null) {
                throw new DomibusCoreException("Could not determine leg for the incoming message");
            }

            // Determine the security profile: prefer the debug override if available, otherwise infer from the incoming message metadata
            securityProfile = debugSecurityProfileOverride != null ? debugSecurityProfileOverride : getSecurityProfile(ebms3MessagingWithSecurityProfileMetadata);

            if (securityProfile == null) {
                throw new DomibusCoreException("Could not determine security profile for the incoming message");
            }
            LOG.debug("Incoming message [{}] matched security profile [{}]", messageId, securityProfile);

            //we need to call this method so that it sets the PModeConstants.PMODE_KEY_CONTEXT_PROPERTY on the message and message exchange
            // TODO IB can I do this?
            if (securityProfileMetadataOverride == null) {
                legConfigurationExtractor.extractMessageConfiguration(securityProfile);
            }

            LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_POLICY_INCOMING_USE, securityProfile);

            message.getInterceptorChain().add(new CheckEBMSHeaderInterceptor());
            message.getInterceptorChain().add(new SOAPMessageBuilderInterceptor());
            message.getInterceptorChain().add(wss4JInInterceptor);

            final SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfile.getCode());
            if (securityProfileConfiguration == null) {
                throw new DomibusCoreException("Could not determine security profile configuration for security profile [" + securityProfile.getCode() + "] for the incoming message");
            }

            message.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, securityProfileConfiguration);

            boolean attachmentsPresent = soapUtil.attachmentExists(message);
            final boolean soapBodyEncryptionEnabled = securityProfileHelper.isSoapBodyEncryptionEnabled(securityProfileConfiguration); // TODO: EDELIVERY-16212 shouldn't this check 'in' encryption parts instead of 'out' encryption parts?
            boolean attachmentsOrSoapBodyPresent = attachmentsPresent || soapBodyEncryptionEnabled;

            signaturePartsValidator.validateSignatureParts(message, soapEnvelopeElement, securityProfileConfiguration, attachmentsPresent, messageId);
            encryptionPartsValidator.validateEncryptionParts(message, soapEnvelopeElement, securityProfileConfiguration, attachmentsPresent, messageId);

            final Map<String, Object> incomingSecurityConfigurationAsMap = securityProfileHelper.getIncomingSecurityConfigurationAsMap(securityProfileConfiguration, attachmentsOrSoapBodyPresent);
            LOG.debug("Using the security profile configuration for the incoming message [{}]", incomingSecurityConfigurationAsMap);
            for (Map.Entry<String, Object> entry : incomingSecurityConfigurationAsMap.entrySet()) {
                message.put(entry.getKey(), entry.getValue());
            }

            saveRawMessageMessageContext(message);
        } catch (EbMS3Exception ex) {
            headerLoggingInterceptor.handleMessage(PhaseInterceptorChain.getCurrentMessage());

            setBindingOperation(message);
            LOG.debug("", ex); // Those errors are expected (no PMode found, therefore DEBUG)
            logIncomingMessagingException(message, ex);
            throw new Fault(ex);
        } catch (DomibusCoreException | IOException e) {
            headerLoggingInterceptor.handleMessage(PhaseInterceptorChain.getCurrentMessage());

            setBindingOperation(message);
            LOG.businessError(DomibusMessageCode.BUS_SECURITY_POLICY_INCOMING_NOT_FOUND, e, securityProfile); // Those errors are not expected
            throw new Fault(EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("no valid security policy found")
                    .refToMessageId(ebms3Messaging != null ? messageId : "unknown")
                    .cause(e)
                    .mshRole(MSHRole.RECEIVING)
                    .build());
        }
    }

    private SecurityProfile getSecurityProfile(Ebms3MessagingWithSecurityProfileMetadata ebms3MessagingWithSecurityProfileMetadata) {
        SecurityProfileMetadata securityProfileMetadata = ebms3MessagingWithSecurityProfileMetadata.getSecurityProfileMetadata();
        return securityProfileProvider.determineSecurityProfile(securityProfileMetadata);
    }

    protected void saveRawMessageMessageContext(SoapMessage message) throws IOException {
        final InputStream inputStream = message.getContent(InputStream.class);
        if (inputStream instanceof ByteArrayInputStream) {
            LOG.trace("Saving the raw message envelope content (to have the encrypted data section)");
            String rawXMLMessage = IOUtils.toString(inputStream, "UTF-8");
            ((ByteArrayInputStream) inputStream).reset();

            message.getExchange().put(RAW_MESSAGE_XML, rawXMLMessage);
        } else {
            throw new DomibusCoreException(DOM_006, "Could not get the message content since it is not a byteArray stream.");
        }
    }

    protected void logIncomingMessagingException(SoapMessage message, EbMS3Exception ex) {
        if (message == null) {
            LOG.debug("SoapMessage is null");
            return;
        }
        try {
            String xml = soapService.getMessagingAsRAWXmlForLogging(message);
            LOG.error("EbMS3Exception [{}] caused by incoming message: [{}]", ex, xml);
        } catch (ConverterException | IOException | EbMS3Exception | TransformerException e) {
            LOG.error("Error while getting Soap Envelope", e);
        }
    }

    protected String getMessageId(Ebms3Messaging ebms3Messaging) {
        if (ebms3Messaging == null) {
            LOG.debug("No messaging provided when extracting message id");
            return null;
        }
        Ebms3UserMessage userMessage = ebms3Messaging.getUserMessage();
        if (userMessage != null && userMessage.getMessageInfo() != null) {
            return userMessage.getMessageInfo().getMessageId();
        }
        Ebms3SignalMessage signalMessage = ebms3Messaging.getSignalMessage();
        if (signalMessage != null && signalMessage.getMessageInfo() != null) {
            return signalMessage.getMessageInfo().getMessageId();
        }
        return null;
    }


}
