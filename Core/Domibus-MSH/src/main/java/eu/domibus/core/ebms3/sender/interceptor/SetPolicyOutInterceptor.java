package eu.domibus.core.ebms3.sender.interceptor;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeConstants;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.crypto.Wss4JMultiDomainCryptoProvider;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;
import eu.domibus.core.ebms3.receiver.SimpleKeystorePasswordCallback;
import eu.domibus.core.ebms3.ws.policy.PolicyService;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.logging.DomibusMessageCode;
import jakarta.xml.soap.SOAPMessage;
import org.apache.commons.lang3.StringUtils;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.ws.policy.PolicyOutInterceptor;
import org.apache.cxf.ws.policy.PolicyVerificationOutInterceptor;
import org.apache.cxf.ws.security.SecurityConstants;
import org.apache.wss4j.common.ConfigurationConstants;
import org.apache.wss4j.common.WSS4JConstants;
import org.apache.wss4j.stax.ext.WSSConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.xml.crypto.dsig.DigestMethod;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

/**
 * This interceptor is responsible for discovery and setup of WS-Security Policies for outgoing messages
 *
 * @author Christian Koch, Stefan Mueller
 * @since 3.0
 */
@Service("setPolicyOutInterceptor")
public class SetPolicyOutInterceptor extends AbstractSoapInterceptor {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SetPolicyOutInterceptor.class);

    @Autowired
    protected PModeProvider pModeProvider;

    @Autowired
    protected SimpleKeystorePasswordCallback simpleKeystorePasswordCallback;

    @Autowired
    private PolicyService policyService;

    @Autowired
    private DomibusConfigurationService domibusConfigurationService;

    @Autowired
    protected SecurityProfileService securityProfileService;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    DomainContextProvider domainContextProvider;

    public SetPolicyOutInterceptor() {
        super(Phase.SETUP);
        this.addBefore(PolicyOutInterceptor.class.getName());
    }

    /**
     * Intercepts a message.
     * Interceptors should NOT invoke handleMessage or handleFault
     * on the next interceptor - the interceptor chain will
     * take care of this.
     *
     * @param message the message to handle
     */
    @Override
    public void handleMessage(final SoapMessage message) throws Fault {
        LOG.debug("SetPolicyOutInterceptor");
        final String pModeKey = (String) message.getContextualProperty(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY);
        LOG.debug("Using pModeKey [{}]", pModeKey);
        message.getExchange().put(PModeConstants.PMODE_KEY_CONTEXT_PROPERTY, pModeKey);
        message.getInterceptorChain().add(new PrepareAttachmentInterceptor());

        final LegConfiguration legConfiguration = this.pModeProvider.getLegConfiguration(pModeKey);

        Security security = legConfiguration.getSecurity();
        SecurityProfile securityProfile = security.getProfile();
        if (securityProfile == null) {
            securityProfile = SecurityProfile.RSA;
        }

        String policyFromSecurity = security.getPolicy();
//        Policy policy;
        try {
//            policy = policyService.parsePolicy("policies/" + policyFromSecurity, securityProfile);
            LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_POLICY_OUTGOING_USE, policyFromSecurity);
        } catch (final ConfigurationException e) {
            LOG.businessError(DomibusMessageCode.BUS_SECURITY_POLICY_OUTGOING_NOT_FOUND, e, policyFromSecurity);
            throw new Fault(EbMS3ExceptionBuilder.getInstance()
                    .ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0004)
                    .message("Could not find policy file " + domibusConfigurationService.getConfigLocation() + "/" + this.pModeProvider.getLegConfiguration(pModeKey).getSecurity())
                    .build());
        }

//        if (!policyService.isNoSecurityPolicy(policy)) {

        //don't encrypt for the test service for the interop event
        boolean encrypt = !StringUtils.contains(pModeKey, "testService");

        //signature
//            final String securityAlgorithm = securityProfileService.getSecurityAlgorithm(policyFromSecurity, securityProfile, legConfiguration.getName());
        setSignatureProperties(message, securityProfile, encrypt);

        //encryption
        message.put(SecurityConstants.USE_ATTACHMENT_ENCRYPTION_CONTENT_ONLY_TRANSFORM, true);
        message.put(ConfigurationConstants.ENC_PROP_FILE, "domibusEncryption.properties");
        String receiverPartyName = extractReceiverPartyName(pModeKey);
        String encryptionAlias = securityProfileService.getCertificateAliasForPurpose(receiverPartyName, securityProfile, CertificatePurpose.ENCRYPT);

        message.put(SecurityConstants.ENCRYPT_USERNAME, encryptionAlias);
        message.put(ConfigurationConstants.ENCRYPTION_USER, encryptionAlias);
        LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_USER_OUTGOING_USE, encryptionAlias);
        message.put(ConfigurationConstants.ENC_SYM_ALGO, WSS4JConstants.AES_128_GCM);

        if (SecurityProfile.ECC == securityProfile) {
            message.put(ConfigurationConstants.ENC_KEY_TRANSPORT, WSS4JConstants.KEYWRAP_AES128);
            message.put(ConfigurationConstants.ENC_KEY_AGREEMENT_METHOD, WSS4JConstants.AGREEMENT_METHOD_X25519);
            message.put(ConfigurationConstants.ENC_KEY_DERIVATION_FUNCTION, WSS4JConstants.KEYDERIVATION_HKDF);
        }
        if (SecurityProfile.ECDSA == securityProfile) {
            message.put(ConfigurationConstants.ENC_KEY_TRANSPORT, WSS4JConstants.KEYWRAP_AES128);
            message.put(ConfigurationConstants.ENC_KEY_AGREEMENT_METHOD, WSS4JConstants.AGREEMENT_METHOD_ECDH_ES);
            message.put(ConfigurationConstants.ENC_KEY_DERIVATION_FUNCTION, WSS4JConstants.KEYDERIVATION_HKDF);
        }
        if (SecurityProfile.RSA == securityProfile) {
            message.put(ConfigurationConstants.ENC_KEY_TRANSPORT, WSS4JConstants.KEYTRANSPORT_RSAOAEP);
            message.put(ConfigurationConstants.ENC_MGF_ALGO, WSS4JConstants.MGF_SHA256);
            message.put(ConfigurationConstants.ENC_DIGEST_ALGO, WSS4JConstants.SHA256);
        }


        //message.put(ConfigurationConstants.ENC_KEY_ID, "DirectReference");//allow all token references
        message.put(ConfigurationConstants.ENCRYPTION_PARTS, "{}cid:Attachments;");
//        }

//        message.put(PolicyConstants.POLICY_OVERRIDE, policy);
//        message.getExchange().put(PolicyConstants.POLICY_OVERRIDE, policy);
    }

    protected void setSignatureProperties(SoapMessage message, SecurityProfile securityProfile, boolean encryption) {
        if(encryption) {
            message.put(ConfigurationConstants.ACTION,
                    ConfigurationConstants.SIGNATURE + " " + ConfigurationConstants.ENCRYPTION);
        } else {
            message.put(ConfigurationConstants.ACTION, ConfigurationConstants.SIGNATURE);
        }

        message.put(ConfigurationConstants.PW_CALLBACK_REF, simpleKeystorePasswordCallback);
        message.put(ConfigurationConstants.SIG_PROP_FILE, "domibusSignature.properties");

        if (SecurityProfile.RSA == securityProfile) {
            String securityAlgorithm = "http://www.w3.org/2001/04/xmldsig-more#rsa-sha256";
//                message.put(SecurityConstants.ASYMMETRIC_SIGNATURE_ALGORITHM, securityAlgorithm);
            message.put(ConfigurationConstants.SIG_ALGO, securityAlgorithm);
            message.getExchange().put(SecurityConstants.ASYMMETRIC_SIGNATURE_ALGORITHM, securityAlgorithm);

            LOG.businessInfo(DomibusMessageCode.BUS_SECURITY_ALGORITHM_OUTGOING_USE, securityAlgorithm);
        }

        final String privateKeyAliasForSigning = getPrivateKeyAliasForSigning(securityProfile);
        message.put(ConfigurationConstants.USER, privateKeyAliasForSigning);
        message.put(ConfigurationConstants.DERIVED_TOKEN_REFERENCE, privateKeyAliasForSigning);
//        message.put(ConfigurationConstants.SIG_KEY_ID, "DirectReference");//allow all token references
        message.put(ConfigurationConstants.SIGNATURE_PARTS, "{}cid:Attachments; "
                + "{Element}{" + WSSConstants.NS_SOAP12 + "}Body;"
                + "{Element}{http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/}Messaging;"
        );
        message.put(ConfigurationConstants.SIG_DIGEST_ALGO, DigestMethod.SHA256);
    }

    protected String getPrivateKeyAliasForSigning(SecurityProfile securityProfile) {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        if (SecurityProfile.ECC == securityProfile) {
            final String privateKeyEccSignAlias = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_SIGN_ALIAS);
            LOG.debug("Using ECC private key [{}]", privateKeyEccSignAlias);
            return privateKeyEccSignAlias;
        }
        if (SecurityProfile.ECDSA == securityProfile) {
            final String privateKeyEcdsaSignAlias = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SECURITY_KEY_PRIVATE_ECDSA_SIGN_ALIAS);
            LOG.debug("Using ECDSA private key [{}]", privateKeyEcdsaSignAlias);
            return privateKeyEcdsaSignAlias;
        }
        final String rsaPrivateKey = domibusPropertyProvider.getProperty(currentDomain, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_SIGN_ALIAS);
        LOG.debug("Using RSA private key [{}]", rsaPrivateKey);
        return rsaPrivateKey;
    }

    protected String extractReceiverPartyName(String pModeKey) {
        String receiverPartyName = null;
        try {
            Party receiverParty = pModeProvider.getReceiverParty(pModeKey);
            if (receiverParty != null) {
                receiverPartyName = receiverParty.getName();
            }
        } catch (ConfigurationException exc) {
            LOG.info("Responder party was not found, will be extracted from pModeKey.");
        }
        if (receiverPartyName == null) {
            receiverPartyName = pModeProvider.getReceiverPartyNameFromPModeKey(pModeKey);
        }

        return receiverPartyName;
    }

    public static class LogAfterPolicyCheckInterceptor extends AbstractSoapInterceptor {
        public LogAfterPolicyCheckInterceptor() {
            super(Phase.POST_STREAM);
            this.addAfter(PolicyVerificationOutInterceptor.class.getName());
        }

        @Override
        public void handleMessage(final SoapMessage message) throws Fault {

            final SOAPMessage soapMessage = message.getContent(SOAPMessage.class);
            soapMessage.removeAllAttachments();
        }
    }
}
