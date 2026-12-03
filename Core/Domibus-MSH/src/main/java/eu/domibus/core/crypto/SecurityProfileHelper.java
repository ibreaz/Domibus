package eu.domibus.core.crypto;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.core.ebms3.receiver.SimpleKeystorePasswordCallback;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.wss4j.common.ConfigurationConstants;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.crypto.spi.AbstractCryptoServiceSpi.KEYSTORE_PERSISTENCE_TYPE_PKCS11;

/**
 * @author Cosmin Baciu
 * @since 5.2
 */
@Service
public class SecurityProfileHelper {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityProfileHelper.class);

    public static final String DOMIBUS_CRYPTO = "domibusCrypto";

    protected SimpleKeystorePasswordCallback simpleKeystorePasswordCallback;
    protected MultiDomainCryptoService multiDomainCryptoService;
    protected DomibusPropertyProvider domibusPropertyProvider;
    protected DomainContextProvider domainContextProvider;

    protected MessageSecurityPartsParser messageSecurityPartsParser;

    public SecurityProfileHelper(SimpleKeystorePasswordCallback simpleKeystorePasswordCallback, MultiDomainCryptoService multiDomainCryptoService, DomibusPropertyProvider domibusPropertyProvider, DomainContextProvider domainContextProvider, MessageSecurityPartsParser messageSecurityPartsParser) {
        this.simpleKeystorePasswordCallback = simpleKeystorePasswordCallback;
        this.multiDomainCryptoService = multiDomainCryptoService;
        this.domibusPropertyProvider = domibusPropertyProvider;
        this.domainContextProvider = domainContextProvider;
        this.messageSecurityPartsParser = messageSecurityPartsParser;
    }

    public boolean isSoapBodyEncryptionEnabled(final String encryptionParts) {
        //normally there is no Soap Body payload for signal messages so encryption is disabled by default
        boolean bodyEncryptionActive = false;

        //Soap Body encryption is active only if the encryption parts contains the Body element
        if (StringUtils.contains(encryptionParts, "{http://www.w3.org/2003/05/soap-envelope}Body")) {
            bodyEncryptionActive = true;
            LOG.debug("Encryption enabled for Soap Body");
        }

        return bodyEncryptionActive;
    }

    public boolean areSecurityProfilesDisabled(Domain domain) {
        return !domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_SECURITY_PROFILES_ACTIVE);
    }


    public boolean areSecurityProfilesDisabled() {
        final Domain currentDomain = domainContextProvider.getCurrentDomain();
        return areSecurityProfilesDisabled(currentDomain);
    }


    public String getSecurityProfilePropertyName(String securityProfileCode, String propertySuffix) {
        return getSecurityProfilePropertyNamePrefix(securityProfileCode) + "." + propertySuffix;

    }

    public String getSecurityProfilePropertyNamePrefix(String securityProfileCode) {
        return DOMIBUS_SECURITY_PROFILE + "." + securityProfileCode;
    }

    public Map<String, Object> getIncomingSecurityConfigurationAsMap(SecurityProfileConfiguration securityProfileConfiguration, boolean attachmentsOrSoapBodyPresent) {
        Map<String, Object> result = new HashMap<>();

        final boolean signatureEnabled = securityProfileConfiguration.isSignatureEnabled();
        final boolean encryptionEnabled = securityProfileConfiguration.isEncryptionEnabled();
        final boolean useEncryption = attachmentsOrSoapBodyPresent && encryptionEnabled;

        result.put(ConfigurationConstants.ACTION, getSecurityActions(signatureEnabled, useEncryption));

        if (signatureEnabled) {
            result.put(ConfigurationConstants.SIG_ALGO, securityProfileConfiguration.getSignatureInSignatureAlgorithm());
            result.put(ConfigurationConstants.SIG_DIGEST_ALGO, securityProfileConfiguration.getSignatureInDigestAlgorithm());
        }

        if (useEncryption) {
            result.put(ConfigurationConstants.ENC_SYM_ALGO, securityProfileConfiguration.getEncryptionInSymAlgorithm());
            result.put(ConfigurationConstants.ENCRYPTION_PARTS, securityProfileConfiguration.getEncryptionInEncryptionParts());

            result.put(ConfigurationConstants.ENC_KEY_TRANSPORT, securityProfileConfiguration.getEncryptionInKeyTransportAlgorithm());

            //start RSA or similar
            result.put(ConfigurationConstants.ENC_MGF_ALGO, securityProfileConfiguration.getEncryptionInMGFAlgorithm());
            result.put(ConfigurationConstants.ENC_DIGEST_ALGO, securityProfileConfiguration.getEncryptionInDigestAlgorithm());
            //end RSA

            //start - for x25519
            result.put(ConfigurationConstants.ENC_KEY_AGREEMENT_METHOD, securityProfileConfiguration.getEncryptionInKeyAgreementMethod());
            result.put(ConfigurationConstants.ENC_KEY_DERIVATION_FUNCTION, securityProfileConfiguration.getEncryptionInKeyDerivationFunction());
            //end - for x25519
        }
        return result;
    }

    /**
     * Returns the WS-Security configuration for an incoming message that is accepted without WS-Security, such as an
     * ebMS error that the other access point returned unsigned: WSS4J requires no security action of it.
     *
     * @return the configuration to put on the incoming CXF message
     */
    public Map<String, Object> getIncomingSecurityConfigurationForUnsecuredMessageAsMap() {
        Map<String, Object> result = new HashMap<>();
        result.put(ConfigurationConstants.ACTION, getSecurityActions(false, false));
        return result;
    }

    public Map<String, Object> getOutgoingSecurityConfigurationAsMap(SecurityProfileConfiguration securityProfileConfiguration, boolean attachmentsOrSoapBodyPresent) {
        Map<String, Object> result = new HashMap<>();

        final boolean signatureEnabled = securityProfileConfiguration.isSignatureEnabled();
        final boolean encryptionEnabled = securityProfileConfiguration.isEncryptionEnabled();
        final boolean useEncryption = attachmentsOrSoapBodyPresent && encryptionEnabled;

        result.put(ConfigurationConstants.ACTION, getSecurityActions(signatureEnabled, useEncryption));
        result.put(ConfigurationConstants.PW_CALLBACK_REF, simpleKeystorePasswordCallback);

        if (signatureEnabled) {
            result.put(WSHandlerConstants.USE_SINGLE_CERTIFICATE, !securityProfileConfiguration.isUsePkiPath() + "");

            result.put(ConfigurationConstants.SIG_ALGO, securityProfileConfiguration.getSignatureOutSignatureAlgorithm());
            result.put(ConfigurationConstants.SIG_KEY_ID, securityProfileConfiguration.getSignatureOutKeyIdentifier());
            // WSS4J signs the parts of both lists. They differ in what happens when a part is not in the message: WSS4J
            // refuses to sign a message that lacks one of its SIGNATURE_PARTS, and skips a missing part of its
            // OPTIONAL_SIGNATURE_PARTS. The SOAP body, the eb:Messaging header and the attachments are signed in every
            // message, and a message without its body or its eb:Messaging header must not be sent. Any other
            // configured SOAP header, such as the Split and Join MessageFragment header, is carried by some messages
            // only, and is signed whenever the message carries it.
            final String signedParts = securityProfileConfiguration.getSignatureOutSignedParts();
            result.put(ConfigurationConstants.SIGNATURE_PARTS, messageSecurityPartsParser.getPartsOfEveryMessage(signedParts));
            result.put(ConfigurationConstants.OPTIONAL_SIGNATURE_PARTS, messageSecurityPartsParser.getHeaderPartsOfSomeMessages(signedParts));
            result.put(ConfigurationConstants.SIG_DIGEST_ALGO, securityProfileConfiguration.getSignatureOutDigestAlgorithm());
            result.put(ConfigurationConstants.SIGNATURE_USER, securityProfileConfiguration.getSignaturePrivateKeyAlias());
            result.put(ConfigurationConstants.USER, securityProfileConfiguration.getSignaturePrivateKeyAlias());
            result.put(ConfigurationConstants.SIG_PROP_REF_ID, DOMIBUS_CRYPTO);
            result.put(DOMIBUS_CRYPTO, multiDomainCryptoService.getCrypto(securityProfileConfiguration.getDomain()));
        }

        if (useEncryption) {
            result.put(ConfigurationConstants.ENC_SYM_ALGO, securityProfileConfiguration.getEncryptionOutSymAlgorithm());
            result.put(ConfigurationConstants.ENC_KEY_ID, securityProfileConfiguration.getEncryptionOutKeyIdentifier());
            result.put(ConfigurationConstants.ENCRYPTION_PARTS, securityProfileConfiguration.getEncryptionOutEncryptionParts());

            result.put(ConfigurationConstants.ENC_KEY_TRANSPORT, securityProfileConfiguration.getEncryptionOutKeyTransportAlgorithm());

            //start RSA or similar
            result.put(ConfigurationConstants.ENC_MGF_ALGO, securityProfileConfiguration.getEncryptionOutMGFAlgorithm());
            result.put(ConfigurationConstants.ENC_DIGEST_ALGO, securityProfileConfiguration.getEncryptionOutDigestAlgorithm());
            //end RSA

            result.put(ConfigurationConstants.ENC_PROP_REF_ID, DOMIBUS_CRYPTO);
            result.put(DOMIBUS_CRYPTO, multiDomainCryptoService.getCrypto(securityProfileConfiguration.getDomain()));

            //start - for x25519
            result.put(ConfigurationConstants.ENC_KEY_AGREEMENT_METHOD, securityProfileConfiguration.getEncryptionOutKeyAgreementMethod());
            result.put(ConfigurationConstants.ENC_KEY_DERIVATION_FUNCTION, securityProfileConfiguration.getEncryptionOutKeyDerivationFunction());
            //end - for x25519
        }

        return result;
    }

    public String getSecurityActions(boolean signatureEnabled, boolean encryptionEnable) {
        if (!signatureEnabled && !encryptionEnable) {
            LOG.debug("No security enabled");
            return WSHandlerConstants.NO_SECURITY;
        }

        String result = "";
        if (signatureEnabled) {
            result += ConfigurationConstants.SIGNATURE;
        }
        if (encryptionEnable) {
            result += " " + ConfigurationConstants.ENCRYPTION;
        }
        return result;
    }
}
