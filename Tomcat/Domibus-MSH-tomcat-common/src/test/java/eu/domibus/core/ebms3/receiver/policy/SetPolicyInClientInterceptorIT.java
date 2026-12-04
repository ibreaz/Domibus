package eu.domibus.core.ebms3.receiver.policy;

import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.ebms3.model.Ebms3MessageInfo;
import eu.domibus.api.ebms3.model.Ebms3MessagingWithSecurityProfileMetadata;
import eu.domibus.api.ebms3.model.Ebms3PullRequest;
import eu.domibus.api.ebms3.model.Ebms3Receipt;
import eu.domibus.api.ebms3.model.Ebms3SignalMessage;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.receiver.interceptor.SOAPMessageBuilderInterceptor;
import eu.domibus.core.ebms3.sender.EbMS3MessageBuilder;
import eu.domibus.core.ebms3.sender.client.DispatchClientProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import eu.domibus.core.message.SoapService;
import eu.domibus.test.common.SoapSampleUtil;
import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.soap.AttachmentPart;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.MimeHeaders;
import jakarta.xml.soap.SOAPConstants;
import jakarta.xml.soap.SOAPMessage;
import jakarta.xml.ws.soap.SOAPFaultException;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.cxf.binding.soap.Soap12;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.PhaseInterceptorChain;
import org.apache.wss4j.common.ext.WSSecurityException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_KEYSTORE_LOCATION;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILES_ACTIVE;
import static eu.domibus.core.ebms3.sender.client.DispatchClientDefaultProvider.MESSAGING_WITH_SECURITY_PROFILE_METADATA;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @since 5.2.2
 * @author Cosmin Baciu
 */
@WireMockTest
public class SetPolicyInClientInterceptorIT extends AbstractTomcatTestIT {

    private static final String PULL_RESPONSE = "PullrequestResponse_1_message.xml";
    private static final String PUSH_RESPONSE = "validAS4Response.xml";

    @Autowired
    private SetPolicyInClientInterceptor interceptor;

    @Autowired
    private SoapSampleUtil soapSampleUtil;

    @Autowired
    private SoapService soapService;

    @Autowired
    private SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    private MessageSecurityPrevalidationInterceptor messageSecurityPrevalidationInterceptor;

    @Autowired
    private DispatchClientProvider dispatchClientProvider;

    @Autowired
    private SecurityProfileService securityProfileService;

    @Autowired
    private MultiDomainCryptoService multiDomainCryptoService;

    @Autowired
    private EbMS3MessageBuilder messageBuilder;

    private WireMockRuntimeInfo wireMockRuntimeInfo;
    private byte[] originalPMode;

    @BeforeEach
    void captureState(WireMockRuntimeInfo wmRuntimeInfo) {
        this.wireMockRuntimeInfo = wmRuntimeInfo;
        var currentPMode = pModeProvider.getCurrentPmode();
        this.originalPMode = currentPMode == null ? null : pModeProvider.getPModeFile(currentPMode.getId());
    }

    @AfterEach
    void clearRawMessageContext() throws Exception {
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.remove();
        if (originalPMode == null) {
            if (pModeProvider.getCurrentPmode() != null) {
                deleteCurrentPMode();
            }
        } else {
            pModeProvider.updatePModes(originalPMode, "restore PMode after SetPolicyInClientInterceptorIT");
        }
    }

    @Test
    void saveRawMessageMessageContextIfPull_savesRawEnvelope_forPullResponse() throws Exception {
        String messageId = UUID.randomUUID() + "@domibus.eu";
        SoapMessage message = soapSampleUtil.createSoapMessage(PULL_RESPONSE, messageId);
        byte[] soapEnvelopeBytes = getSoapEnvelopeBytes(PULL_RESPONSE, messageId);

        interceptor.saveRawMessageMessageContextIfPull(soapService.getMessageWithSecurityProfileMetadata(
                soapService.getSoapEnvelope(message, soapEnvelopeBytes)), soapEnvelopeBytes);

        assertEquals(new String(soapEnvelopeBytes, StandardCharsets.UTF_8),
                SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
    }

    @Test
    void saveRawMessageMessageContextIfPull_doesNotSaveRawEnvelope_forPushResponse() throws Exception {
        String messageId = UUID.randomUUID() + "@domibus.eu";
        SoapMessage message = soapSampleUtil.createSoapMessage(PUSH_RESPONSE, messageId);
        byte[] soapEnvelopeBytes = getSoapEnvelopeBytes(PUSH_RESPONSE, messageId);
        SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");

        interceptor.saveRawMessageMessageContextIfPull(soapService.getMessageWithSecurityProfileMetadata(
                soapService.getSoapEnvelope(message, soapEnvelopeBytes)), soapEnvelopeBytes);

        assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void handleMessage_resolvesPullUserMessageProfileAndPrevalidatesEvenWhenDetectionDisabled(boolean detectIncomingProfile) throws Exception {
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        try {
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, detectIncomingProfile);
            String messageId = UUID.randomUUID() + "@domibus.eu";
            byte[] responseBytes = getSoapEnvelopeBytes(PULL_RESPONSE, messageId);
            SoapMessage message = createClientResponseSoapMessage(responseBytes);
            message.getExchange().put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY,
                    soapSampleUtil.composePModeKey("red_gw", "blue_gw", "testService1", "tc1Action", "", "pullTestcase1tc1Action"));
            SecurityProfileConfiguration outgoingConfiguration = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst")
                    .copy()
                    .encryptionInEncryptionParts("{}cid:Attachments;{Content}{http://www.w3.org/2003/05/soap-envelope}Body;");
            message.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, outgoingConfiguration);

            interceptor.handleMessage(message);

            SecurityProfileConfiguration configuration = (SecurityProfileConfiguration) message.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            assertEquals("rsa", configuration.getSecurityProfile().getCode());
            Ebms3MessagingWithSecurityProfileMetadata metadata = (Ebms3MessagingWithSecurityProfileMetadata) message.get(MESSAGING_WITH_SECURITY_PROFILE_METADATA);
            assertEquals("rsa", securityProfileProvider.determineSecurityProfile(metadata.getSecurityProfileMetadata()).getCode());
            SOAPMessage response = soapSampleUtil.createSOAPMessage(PULL_RESPONSE, messageId);
            message.setContent(SOAPMessage.class, response);

            Assertions.assertDoesNotThrow(() -> messageSecurityPrevalidationInterceptor.handleMessage(message));
            new SOAPMessageBuilderInterceptor().handleMessage(message);

            assertSame(metadata, response.getProperty(MESSAGING_WITH_SECURITY_PROFILE_METADATA));
            assertEquals(new String(responseBytes, StandardCharsets.UTF_8),
                    SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void handleMessage_respectsDetectionSettingForPushSignalResponse(boolean detectIncomingProfile) throws Exception {
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalSkiEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.enabled");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        try {
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_ski.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, detectIncomingProfile);
            SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");

            String messageId = UUID.randomUUID() + "@domibus.eu";
            SoapMessage message = createClientResponseSoapMessage(getSoapEnvelopeBytes(PUSH_RESPONSE, messageId));
            message.getExchange().put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY,
                    soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pushTestcase1tc1Action"));
            message.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION,
                    securityProfileProvider.getSecurityProfileConfiguration("rsa_bst"));

            interceptor.handleMessage(message);

            SecurityProfileConfiguration configuration = (SecurityProfileConfiguration) message.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION);
            assertEquals(detectIncomingProfile ? "rsa_ski" : "rsa_bst", configuration.getSecurityProfile().getCode());
            assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.enabled", originalSkiEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void handleMessage_allowsNonEbmsSoapFaultResponseWithoutThrowingParseFault(boolean detectIncomingProfile) throws Exception {
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        String faultXml = "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap:Body><soap:Fault><soap:Code><soap:Value>soap:Sender</soap:Value></soap:Code>"
                + "<soap:Reason><soap:Text xml:lang=\"en\">A security error was encountered when verifying the message</soap:Text></soap:Reason>"
                + "</soap:Fault></soap:Body></soap:Envelope>";
        try {
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, detectIncomingProfile);
            SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");

            byte[] faultBytes = faultXml.getBytes(StandardCharsets.UTF_8);
            SoapMessage message = createClientResponseSoapMessage(faultBytes);
            message.getExchange().put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY,
                    soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pushTestcase1tc1Action"));
            SecurityProfileConfiguration outgoingConfiguration = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst");
            message.getExchange().put(PModeConstants.SECURITY_PROFILE_CONFIGURATION, outgoingConfiguration);

            Assertions.assertDoesNotThrow(() -> interceptor.handleMessage(message));
            assertSame(outgoingConfiguration, message.getExchange().get(PModeConstants.SECURITY_PROFILE_CONFIGURATION));
            assertNull(message.get(MESSAGING_WITH_SECURITY_PROFILE_METADATA));
            assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());

            SOAPMessage saajFault = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL)
                    .createMessage(null, new ByteArrayInputStream(faultBytes));
            if (saajFault.getSOAPPart().getEnvelope().getHeader() == null) {
                saajFault.getSOAPPart().getEnvelope().addHeader();
            }
            message.setContent(SOAPMessage.class, saajFault);
            Assertions.assertDoesNotThrow(() -> messageSecurityPrevalidationInterceptor.handleMessage(message));
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void dispatch_nonEbmsSoapFaultResponse_propagatesThroughCheckFaultInterceptorAndMSHDispatcher(boolean detectIncomingProfile) throws Exception {
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        String endpointPath = "/domibus/services/msh-fault-" + detectIncomingProfile;
        String faultReason = "A security error was encountered when verifying the message";
        String faultXml = "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\">"
                + "<soap:Body><soap:Fault><soap:Code><soap:Value>soap:Sender</soap:Value></soap:Code>"
                + "<soap:Reason><soap:Text xml:lang=\"en\">" + faultReason + "</soap:Text></soap:Reason>"
                + "</soap:Fault></soap:Body></soap:Envelope>";
        try {
            uploadPMode(wireMockRuntimeInfo.getHttpPort());
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, detectIncomingProfile);
            SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");

            stubFor(post(urlEqualTo(endpointPath))
                    .willReturn(aResponse()
                            .withStatus(500)
                            .withHeader("Content-Type", "application/soap+xml")
                            .withBody(faultXml)));

            MSHDispatcher realDispatcher = createRealDispatcher();
            SOAPMessage pullRequest = createPullRequestSoapMessage();
            LegConfiguration pullLeg = pModeProvider.getLegConfigurationByName("pullTestcase1tc1Action");
            String pModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pullTestcase1tc1Action");
            SecurityProfileConfiguration outgoingConfig = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst")
                    .copy()
                    .signaturePrivateKeyAlias("blue_gw_rsa_sign");

            EbMS3Exception exception = Assertions.assertThrows(EbMS3Exception.class,
                    () -> realDispatcher.dispatch(pullRequest, wireMockRuntimeInfo.getHttpBaseUrl() + endpointPath,
                            false, outgoingConfig, pullLeg, pModeKey));

            verify(1, postRequestedFor(urlEqualTo(endpointPath)));
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0005, exception.getEbMS3ErrorCode());
            SOAPFaultException soapFaultException = ExceptionUtils.throwableOfType(exception, SOAPFaultException.class);
            assertNotNull(soapFaultException);
            assertTrue(soapFaultException.getMessage().contains(faultReason));
            assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
        }
    }

    @Test
    void dispatch_pushSignalResponse_executesWss4jVerificationAccordingToDetectionSetting() throws Exception {
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalSkiEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_ski.enabled");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        try {
            uploadPMode(wireMockRuntimeInfo.getHttpPort());
            MSHDispatcher realDispatcher = createRealDispatcher();
            LegConfiguration pushLeg = pModeProvider.getLegConfigurationByName("pushTestcase1tc1Action");

            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_ski.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            SecurityProfileConfiguration redSkiSigningConfig = securityProfileProvider.getSecurityProfileConfiguration("rsa_ski")
                    .copy()
                    .legacyConfiguration(true)
                    .signaturePrivateKeyAlias("red_gw")
                    .encryptionEnabled(false);

            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            stubFor(post(urlEqualTo("/capture-signal"))
                    .willReturn(aResponse().withStatus(500)));
            String capturePModeKey = soapSampleUtil.composePModeKey("red_gw", "blue_gw", "testService1", "tc1Action", "", "pushTestcase1tc1Action");
            String userMessageId = UUID.randomUUID() + "@domibus.eu";
            SOAPMessage rawReceiptSignal = createReceiptSignalSoapMessage(userMessageId);
            Assertions.assertThrows(EbMS3Exception.class,
                    () -> realDispatcher.dispatch(rawReceiptSignal, wireMockRuntimeInfo.getHttpBaseUrl() + "/capture-signal",
                            false, redSkiSigningConfig, pushLeg, capturePModeKey));
            verify(1, postRequestedFor(urlEqualTo("/capture-signal")));
            ServeEvent capturedSignalEvent = findServeEvent("/capture-signal");

            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_ski.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);

            String disabledEndpoint = "/domibus/services/msh-signal-disabled";
            String enabledEndpoint = "/domibus/services/msh-signal-enabled";
            for (String path : List.of(disabledEndpoint, enabledEndpoint)) {
                stubFor(post(urlEqualTo(path))
                        .willReturn(aResponse()
                                .withStatus(200)
                                .withHeader("Content-Type", capturedSignalEvent.getRequest().getHeaders().getHeader("Content-Type").firstValue())
                                .withBody(capturedSignalEvent.getRequest().getBody())));
            }

            String pModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pushTestcase1tc1Action");
            SecurityProfileConfiguration outgoingConfig = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst")
                    .copy()
                    .signaturePrivateKeyAlias("blue_gw_rsa_sign")
                    .signatureInSignatureAlgorithm("http://www.w3.org/2001/04/xmldsig-more#rsa-sha512");

            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, false);
            SOAPMessage firstRequest = createPushUserMessage(userMessageId);
            EbMS3Exception mismatchException = Assertions.assertThrows(EbMS3Exception.class,
                    () -> realDispatcher.dispatch(firstRequest, wireMockRuntimeInfo.getHttpBaseUrl() + disabledEndpoint,
                            true, outgoingConfig, pushLeg, pModeKey));
            assertPushUserMessageSent(disabledEndpoint, userMessageId);
            assertEquals(ErrorCode.EbMS3ErrorCode.EBMS_0103, mismatchException.getEbMS3ErrorCode());
            assertNotNull(ExceptionUtils.throwableOfType(mismatchException, WSSecurityException.class));

            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, true);
            SetPolicyInClientInterceptor.RAW_MESSAGE_XML.set("stale raw message");
            SOAPMessage secondRequest = createPushUserMessage(userMessageId);
            SOAPMessage verifiedResponse = Assertions.assertDoesNotThrow(
                    () -> realDispatcher.dispatch(secondRequest, wireMockRuntimeInfo.getHttpBaseUrl() + enabledEndpoint,
                            true, outgoingConfig, pushLeg, pModeKey));
            assertPushUserMessageSent(enabledEndpoint, userMessageId);

            Ebms3MessagingWithSecurityProfileMetadata metadata =
                    (Ebms3MessagingWithSecurityProfileMetadata) verifiedResponse.getProperty(MESSAGING_WITH_SECURITY_PROFILE_METADATA);
            assertNotNull(metadata);
            assertEquals("rsa_ski", securityProfileProvider.determineSecurityProfile(metadata.getSecurityProfileMetadata()).getCode());
            assertEquals(userMessageId, metadata.getEbms3Messaging().getSignalMessage().getMessageInfo().getRefToMessageId());
            assertNotNull(metadata.getEbms3Messaging().getSignalMessage().getReceipt());
            assertNull(SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get());
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_ski.enabled", originalSkiEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
        }
    }

    @Test
    void dispatch_pullUserMessageResponse_verifiesAndDecryptsThroughWss4jEvenWhenDetectionDisabled(@TempDir Path tempDir) throws Exception {
        var currentDomain = domainContextProvider.getCurrentDomain();
        String originalKeystoreLocation = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION);
        String originalActive = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE);
        String originalBstEnabled = domibusPropertyProvider.getProperty("domibus.security.profile.rsa_bst.enabled");
        String originalRsaDecryptAlias = domibusPropertyProvider.getProperty("domibus.security.profile.rsa.key.private.decrypt.alias");
        String originalDetection = domibusPropertyProvider.getProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE);
        String expectedPayload = "<hello>pull-wss4j-payload</hello>";
        String pullEndpoint = "/domibus/services/msh-pull";
        try {
            uploadPMode(wireMockRuntimeInfo.getHttpPort());
            MSHDispatcher realDispatcher = createRealDispatcher();
            LegConfiguration pullLeg = pModeProvider.getLegConfigurationByName("pullTestcase1tc1Action");

            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            stubFor(post(urlEqualTo("/capture-pull"))
                    .willReturn(aResponse().withStatus(500)));

            String userMessageId = UUID.randomUUID() + "@domibus.eu";
            SOAPMessage rawUserMessage = soapSampleUtil.createSOAPMessage("soapEnvelope-raw.xml", userMessageId, Collections.emptyList(), false);
            AttachmentPart attachmentPart = rawUserMessage.createAttachmentPart(
                    new DataHandler(new ByteArrayDataSource(expectedPayload.getBytes(StandardCharsets.UTF_8), "text/xml")));
            attachmentPart.setContentId("<message>");
            attachmentPart.setContentType("text/xml");
            rawUserMessage.addAttachmentPart(attachmentPart);
            rawUserMessage.saveChanges();

            SecurityProfileConfiguration responderRsaConfig = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault("rsa")
                    .copy()
                    .legacyConfiguration(true)
                    .signaturePrivateKeyAlias("red_gw");
            String capturePModeKey = soapSampleUtil.composePModeKey("red_gw", "blue_gw", "testService1", "tc1Action", "", "pullTestcase1tc1Action");
            Assertions.assertThrows(EbMS3Exception.class,
                    () -> realDispatcher.dispatch(rawUserMessage, wireMockRuntimeInfo.getHttpBaseUrl() + "/capture-pull",
                            true, responderRsaConfig, pullLeg, capturePModeKey));
            verify(1, postRequestedFor(urlEqualTo("/capture-pull")));

            ServeEvent capturedEvent = findServeEvent("/capture-pull");
            HttpHeader capturedContentType = capturedEvent.getRequest().getHeaders().getHeader("Content-Type");
            byte[] capturedWireMessage = capturedEvent.getRequest().getBody();

            Path profileKeystorePath = createProfileKeystoreWithDecryptAndSignAliases(tempDir);
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION, profileKeystorePath.toString());
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.alias", "blue_gw_rsa_decrypt");
            domibusPropertyProvider.setBooleanProperty("domibus.security.profile.rsa_bst.enabled", true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, true);
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, false);
            multiDomainCryptoService.resetKeyStore(currentDomain);

            stubFor(post(urlEqualTo(pullEndpoint))
                    .willReturn(aResponse()
                            .withStatus(200)
                            .withHeader("Content-Type", capturedContentType.firstValue())
                            .withBody(capturedWireMessage)));

            SecurityProfileConfiguration outgoingPullRequestConfig = securityProfileProvider.getSecurityProfileConfiguration("rsa_bst")
                    .copy()
                    .signaturePrivateKeyAlias("blue_gw_rsa_sign")
                    .signatureInSignatureAlgorithm("http://www.w3.org/2001/04/xmldsig-more#rsa-sha512")
                    .encryptionInEncryptionParts("{}cid:Attachments;{Content}{http://www.w3.org/2003/05/soap-envelope}Body;");
            String pullPModeKey = soapSampleUtil.composePModeKey("blue_gw", "red_gw", "testService1", "tc1Action", "", "pullTestcase1tc1Action");
            SOAPMessage pullRequest = createPullRequestSoapMessage();

            SOAPMessage pullResponse = Assertions.assertDoesNotThrow(
                    () -> realDispatcher.dispatch(pullRequest, wireMockRuntimeInfo.getHttpBaseUrl() + pullEndpoint,
                            false, outgoingPullRequestConfig, pullLeg, pullPModeKey));
            verify(1, postRequestedFor(urlEqualTo(pullEndpoint)));

            Ebms3MessagingWithSecurityProfileMetadata metadata =
                    (Ebms3MessagingWithSecurityProfileMetadata) pullResponse.getProperty(MESSAGING_WITH_SECURITY_PROFILE_METADATA);
            assertNotNull(metadata);
            assertEquals("rsa", securityProfileProvider.determineSecurityProfile(metadata.getSecurityProfileMetadata()).getCode());
            assertEquals(userMessageId, metadata.getEbms3Messaging().getUserMessage().getMessageInfo().getMessageId());

            String rawResponseEnvelope = SetPolicyInClientInterceptor.RAW_MESSAGE_XML.get();
            assertNotNull(rawResponseEnvelope);
            assertTrue(rawResponseEnvelope.contains("EncryptedData"));

            assertTrue(pullResponse.getAttachments().hasNext());
            AttachmentPart decryptedAttachment = pullResponse.getAttachments().next();
            String decryptedPayload = IOUtils.toString(decryptedAttachment.getDataHandler().getInputStream(), StandardCharsets.UTF_8);
            assertEquals(expectedPayload, decryptedPayload);
        } finally {
            domibusPropertyProvider.setBooleanProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, false);
            domibusPropertyProvider.setProperty(currentDomain, DOMIBUS_SECURITY_KEYSTORE_LOCATION, originalKeystoreLocation);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa.key.private.decrypt.alias", originalRsaDecryptAlias);
            domibusPropertyProvider.setProperty("domibus.security.profile.rsa_bst.enabled", originalBstEnabled);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_PROFILES_ACTIVE, originalActive);
            domibusPropertyProvider.setProperty(DOMIBUS_SECURITY_CLIENT_DETERMINE_INCOMING_SECURITY_PROFILE, originalDetection);
            multiDomainCryptoService.resetKeyStore(currentDomain);
        }
    }

    private ServeEvent findServeEvent(String url) {
        List<ServeEvent> serveEvents = wireMockRuntimeInfo.getWireMock().getServeEvents();
        return serveEvents.stream()
                .filter(event -> url.equals(event.getRequest().getUrl()))
                .findFirst()
                .orElseThrow();
    }

    private Path createProfileKeystoreWithDecryptAndSignAliases(Path tempDir) throws Exception {
        char[] password = "test123".toCharArray();
        KeyStore sourceKeystore = KeyStore.getInstance("PKCS12");
        try (InputStream is = new ClassPathResource("domains/default/keystores/gateway_keystore.p12").getInputStream()) {
            sourceKeystore.load(is, password);
        }
        Key bluePrivateKey = sourceKeystore.getKey("blue_gw", password);
        Certificate[] blueChain = sourceKeystore.getCertificateChain("blue_gw");

        KeyStore profileKeystore = KeyStore.getInstance("PKCS12");
        profileKeystore.load(null, password);
        profileKeystore.setKeyEntry("blue_gw_rsa_decrypt", bluePrivateKey, password, blueChain);
        profileKeystore.setKeyEntry("blue_gw_rsa_sign", bluePrivateKey, password, blueChain);

        Path outputPath = tempDir.resolve("profile_keystore.p12");
        try (OutputStream os = Files.newOutputStream(outputPath)) {
            profileKeystore.store(os, password);
        }
        return outputPath;
    }

    private MSHDispatcher createRealDispatcher() {
        MSHDispatcher realDispatcher = new MSHDispatcher();
        ReflectionTestUtils.setField(realDispatcher, "dispatchClientProvider", dispatchClientProvider);
        ReflectionTestUtils.setField(realDispatcher, "domibusPropertyProvider", domibusPropertyProvider);
        ReflectionTestUtils.setField(realDispatcher, "domainContextProvider", domainContextProvider);
        ReflectionTestUtils.setField(realDispatcher, "securityProfileService", securityProfileService);
        return realDispatcher;
    }

    private SOAPMessage createPushUserMessage(String messageId) throws Exception {
        return soapSampleUtil.createSOAPMessage("soapEnvelope-push-raw.xml", messageId, false);
    }

    private void assertPushUserMessageSent(String endpoint, String messageId) throws Exception {
        verify(1, postRequestedFor(urlEqualTo(endpoint)));
        var request = findServeEvent(endpoint).getRequest();
        MimeHeaders headers = new MimeHeaders();
        headers.addHeader("Content-Type", request.getHeader("Content-Type"));
        SOAPMessage wireMessage = MessageFactory.newInstance(SOAPConstants.SOAP_1_2_PROTOCOL)
                .createMessage(headers, new ByteArrayInputStream(request.getBody()));
        var messaging = soapService.getMessageWithSecurityProfileMetadata(wireMessage.getSOAPPart().getEnvelope()).getEbms3Messaging();
        assertNotNull(messaging.getUserMessage());
        assertNull(messaging.getSignalMessage());
        assertEquals(messageId, messaging.getUserMessage().getMessageInfo().getMessageId());
        assertEquals("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC", messaging.getUserMessage().getMpc());
        assertEquals(1, wireMessage.countAttachments());
    }

    private SOAPMessage createReceiptSignalSoapMessage(String refToMessageId) throws EbMS3Exception {
        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        Ebms3Receipt receipt = new Ebms3Receipt();
        receipt.getAny().add("receipt");
        signalMessage.setReceipt(receipt);
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId(UUID.randomUUID() + "@domibus.eu");
        messageInfo.setRefToMessageId(refToMessageId);
        messageInfo.setTimestamp(new Date());
        signalMessage.setMessageInfo(messageInfo);
        return messageBuilder.buildSOAPMessage(signalMessage, null);
    }

    private SOAPMessage createPullRequestSoapMessage() throws EbMS3Exception {
        Ebms3SignalMessage signalMessage = new Ebms3SignalMessage();
        Ebms3PullRequest pullRequest = new Ebms3PullRequest();
        pullRequest.setMpc("http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/pull");
        signalMessage.setPullRequest(pullRequest);
        Ebms3MessageInfo messageInfo = new Ebms3MessageInfo();
        messageInfo.setMessageId(UUID.randomUUID() + "@domibus.eu");
        messageInfo.setTimestamp(new Date());
        signalMessage.setMessageInfo(messageInfo);
        return messageBuilder.buildSOAPMessage(signalMessage, null);
    }

    private SoapMessage createClientResponseSoapMessage(byte[] soapEnvelopeBytes) {
        SoapMessage soapMessage = new SoapMessage(Soap12.getInstance());
        soapMessage.setContent(InputStream.class, new ByteArrayInputStream(soapEnvelopeBytes));
        soapMessage.setInterceptorChain(new PhaseInterceptorChain(new TreeSet<>()));
        soapMessage.setExchange(new ExchangeImpl());
        soapMessage.put(Message.INBOUND_MESSAGE, true);
        soapMessage.put(Message.REQUESTOR_ROLE, true);
        return soapMessage;
    }

    private byte[] getSoapEnvelopeBytes(String filename, String messageId) throws IOException {
        ClassPathResource resource = new ClassPathResource("dataset/as4/" + filename);
        String soapEnvelope = IOUtils.toString(resource.getInputStream(), StandardCharsets.UTF_8);
        return StringUtils.replace(soapEnvelope, "MESSAGE_ID", messageId)
                .getBytes(StandardCharsets.UTF_8);
    }
}
