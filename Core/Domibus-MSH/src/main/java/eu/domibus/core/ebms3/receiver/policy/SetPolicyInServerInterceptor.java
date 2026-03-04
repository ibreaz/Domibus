package eu.domibus.core.ebms3.receiver.policy;

import eu.domibus.api.ebms3.model.Ebms3Messaging;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.MSHRole;
import eu.domibus.common.ErrorCode;
import eu.domibus.api.property.DomibusPropertyMetadataManagerSPI;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.SecurityProfileService;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.mapper.Ebms3Converter;
import eu.domibus.core.ebms3.receiver.interceptor.CheckEBMSHeaderInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.HeaderLoggingInterceptor;
import eu.domibus.core.ebms3.receiver.interceptor.SOAPMessageBuilderInterceptor;
import eu.domibus.core.ebms3.receiver.leg.LegConfigurationExtractor;
import eu.domibus.core.ebms3.receiver.leg.ServerInMessageLegConfigurationFactory;
import eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider;
import eu.domibus.core.message.UserMessageDao;
import eu.domibus.core.message.TestMessageValidator;
import eu.domibus.core.message.UserMessageErrorCreator;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import eu.domibus.messaging.MessageConstants;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.cxf.transport.http.AbstractHTTPDestination;
import org.apache.cxf.ws.policy.PolicyConstants;
import org.apache.cxf.ws.security.SecurityConstants;
import org.apache.neethi.Policy;
import org.apache.neethi.builders.converters.ConverterException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletResponse;
import javax.ws.rs.HttpMethod;
import javax.xml.bind.JAXBException;
import javax.xml.transform.TransformerException;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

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

    private final SecurityProfileService securityProfileService;

    @Autowired(required = false)
    protected PModeProvider pModeProvider;

    @Autowired(required = false)
    protected UserMessageDao userMessageDao;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    public SetPolicyInServerInterceptor(ServerInMessageLegConfigurationFactory serverInMessageLegConfigurationFactory,
                                        TestMessageValidator testMessageValidator,
                                        Ebms3Converter ebms3Converter,
                                        HeaderLoggingInterceptor headerLoggingInterceptor,
                                        UserMessageErrorCreator userMessageErrorCreator,
                                        SecurityProfileService securityProfileService) {
        this.serverInMessageLegConfigurationFactory = serverInMessageLegConfigurationFactory;
        this.testMessageValidator = testMessageValidator;
        this.ebms3Converter = ebms3Converter;
        this.headerLoggingInterceptor = headerLoggingInterceptor;
        this.userMessageErrorCreator = userMessageErrorCreator;
        this.securityProfileService = securityProfileService;
    }

    @Override
    public void handleMessage(SoapMessage message) throws Fault { // TODO IB debug this
        final String httpMethod = (String) message.get("org.apache.cxf.request.method");
        //TODO add the below logic to a separate interceptor
        if (StringUtils.containsIgnoreCase(httpMethod, HttpMethod.GET)) {
            LOG.debug("Detected GET request on MSH: aborting the interceptor chain");
            message.getInterceptorChain().abort();

            final HttpServletResponse response = (HttpServletResponse) message.get(AbstractHTTPDestination.HTTP_RESPONSE);
            response.setStatus(HttpServletResponse.SC_OK);
            try {
                response.getWriter().println(domibusVersionService.getBuildDetails());
            } catch (IOException ex) {
                throw new Fault(ex);
            }
            return;
        }

        // NOTE on inbound WS-Security processing and whitespace normalization:
        //  - This interceptor is part of the Apache CXF inbound chain executed BEFORE the
        //    JAX-WS Provider.invoke (see MSHWebservice.invoke).
        //  - Based on the applied WS-Policy, CXF wires in WSS4J security interceptors that
        //    verify the XML Signature/Digests of the incoming message (e.g., via
        //    org.apache.wss4j.dom.processor.SignatureProcessor).
        //  - During signature verification, WSS4J performs canonicalization/normalization of the
        //    signed XML parts. Canonicalization removes or normalizes insignificant inter-element
        //    whitespace. As a result, spacing that existed only as formatting between elements in
        //    the original SOAP Envelope may not be preserved by the time we reach business code.

        String policyName = null;
        LegConfiguration legConfiguration = null;
        Ebms3Messaging ebms3Messaging = null;

        try {
            ebms3Messaging = soapService.getMessage(message);
            message.getExchange().put(MessageConstants.EMBS3_MESSAGING_OBJECT, ebms3Messaging);
            message.put(DispatchClientDefaultProvider.MESSAGING_KEY_CONTEXT_PROPERTY, ebms3Messaging);

            boolean test = true;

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

            if (StringUtils.isNotBlank(testMessageId)) {
                // Attempt to load the LegConfiguration of a specific message for debugging purposes
                try {
                    if (userMessageDao != null && pModeProvider != null) {
                        final UserMessage um = userMessageDao.findByMessageId(testMessageId, testMSHRole);
                        if (um != null) {
                            legConfiguration = pModeProvider.getLegConfiguration(um, testMSHRole);
                            if (legConfiguration != null) {
                                LOG.debug("Loaded LegConfiguration [{}] for debug message [{}]", legConfiguration.getName(), testMessageId);
                            } else {
                                LOG.error("Could not resolve LegConfiguration for debug message [{}]; will fall back to extractor.", testMessageId);
                            }
                        } else {
                            LOG.debug("Debug message with id [{}] not found; will fall back to extractor.", testMessageId);
                        }
                    } else {
                        LOG.debug("PModeProvider/UserMessageDao not available — falling back to extractor for incoming message.");
                    }
                } catch (Exception ex) {
                    LOG.debug("Exception while trying to load LegConfiguration for debug message [{}] — falling back to extractor.", testMessageId, ex);
                }
            }

            if (legConfiguration == null) {
                // Fallback to extractor if debug path not configured or failed to resolve
                LegConfigurationExtractor legConfigurationExtractor = serverInMessageLegConfigurationFactory.extractMessageConfiguration(message, ebms3Messaging);
                if (legConfigurationExtractor == null) return;
                legConfiguration = legConfigurationExtractor.extractMessageConfiguration();
            }
            policyName = legConfiguration.getSecurity().getPolicy();
            Policy policy = policyService.parsePolicy("policies" + File.separator + policyName, legConfiguration.getSecurity().getProfile());

            LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_POLICY_INCOMING_USE, policyName);

            message.getExchange().put(PolicyConstants.POLICY_OVERRIDE, policy);
            message.put(PolicyConstants.POLICY_OVERRIDE, policy);
            message.getInterceptorChain().add(new CheckEBMSHeaderInterceptor());
            message.getInterceptorChain().add(new SOAPMessageBuilderInterceptor());

            String securityAlgorithm = securityProfileService.getSecurityAlgorithm(legConfiguration);

            message.put(SecurityConstants.ASYMMETRIC_SIGNATURE_ALGORITHM, securityAlgorithm);
            message.getExchange().put(SecurityConstants.ASYMMETRIC_SIGNATURE_ALGORITHM, securityAlgorithm);
            LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_ALGORITHM_INCOMING_USE, securityAlgorithm);

            saveRawMessageMessageContext(message);
        } catch (EbMS3Exception ex) {
            headerLoggingInterceptor.handleMessage(PhaseInterceptorChain.getCurrentMessage());

            setBindingOperation(message);
            LOG.debug("", ex); // Those errors are expected (no PMode found, therefore DEBUG)
            logIncomingMessagingException(message, ex);
            throw new Fault(ex);
        } catch (IOException | JAXBException e) {
            headerLoggingInterceptor.handleMessage(PhaseInterceptorChain.getCurrentMessage());

            setBindingOperation(message);
            LOG.businessError(DomibusMessageCode.BUS_SECURITY_POLICY_INCOMING_NOT_FOUND, e, policyName); // Those errors are not expected
            throw new Fault(EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0010)
                    .message("no valid security policy found")
                    .refToMessageId("unknown")
                    .cause(e)
                    .mshRole(MSHRole.RECEIVING)
                    .build());
        }
    }

    protected void saveRawMessageMessageContext(SoapMessage message) throws IOException {
        final InputStream inputStream = message.getContent(InputStream.class);
        if (inputStream instanceof ByteArrayInputStream) {
            LOG.trace("Saving the raw message envelope content (to have the encrypted data section)");
            String rawXMLMessage = IOUtils.toString(inputStream, "UTF-8");
            ((ByteArrayInputStream) inputStream).reset();

            message.getExchange().put(RAW_MESSAGE_XML, rawXMLMessage);
//            PhaseInterceptorChain.setCurrentMessage()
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
            String xml = soapService.getMessagingAsRAWXml(message);
            LOG.error("EbMS3Exception [{}] caused by incoming message: [{}]", ex, xml);
        } catch (ConverterException | IOException | EbMS3Exception | TransformerException e) {
            LOG.error("Error while getting Soap Envelope", e);
        }
    }

}
