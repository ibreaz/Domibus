package eu.domibus.core.crypto.spi;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.exceptions.DomibusCoreException;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.pki.SecurityProfileService;
import eu.domibus.api.pmode.PModeException;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.SecurityProfileException;
import eu.domibus.api.util.RegexUtil;
import eu.domibus.core.crypto.SecurityProfileProviderImpl;
import eu.domibus.core.crypto.spi.model.AuthorizationError;
import eu.domibus.core.crypto.spi.model.AuthorizationException;
import eu.domibus.core.crypto.spi.model.UserMessagePmodeData;
import eu.domibus.core.message.MessageExchangeService;
import eu.domibus.core.message.pull.PullContext;
import eu.domibus.core.pmode.provider.PModeProvider;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicPartyNameGenerator;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.Identifier;
import eu.domibus.ext.domain.PullRequestDTO;
import eu.domibus.ext.domain.SecurityProfileDTO;
import eu.domibus.ext.domain.UserMessageDTO;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Validate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.KeyStoreException;
import java.security.cert.X509Certificate;
import java.util.*;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.apache.commons.lang3.StringUtils.trimToEmpty;

/**
 * @author Thomas Dussart, Ioana Dragusanu
 * @since 4.1
 * <p>
 * Default authorization implementation.
 */
@Component
public class DefaultAuthorizationServiceSpiImpl implements AuthorizationServiceSpi, DomibusIamSpiVersionProvider {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultAuthorizationServiceSpiImpl.class);

    protected static final String DEFAULT_IAM_AUTHORIZATION_IDENTIFIER = "DEFAULT_AUTHORIZATION_SPI";

    private final DynamicPartyNameGenerator dynamicPartyNameGenerator;

    /** Shares discovery's name generator to recognize generated names before adapting the certificate subject check. */
    public DefaultAuthorizationServiceSpiImpl(DynamicPartyNameGenerator dynamicPartyNameGenerator) {
        this.dynamicPartyNameGenerator = dynamicPartyNameGenerator;
    }

    @Autowired
    private MessageExchangeService messageExchangeService;

    @Autowired
    private PModeProvider pModeProvider;

    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Autowired
    private RegexUtil regexUtil;

    @Autowired
    MultiDomainCryptoService multiDomainCertificateProvider;

    @Autowired
    DomainContextProvider domainProvider;

    @Autowired
    CertificateService certificateService;

    @Autowired
    protected SecurityProfileProviderImpl securityProfileProvider;

    @Autowired
    SecurityProfileService securityProfileService;

    @Autowired
    protected DomainContextProvider domainContextProvider;


    /**
     * {@inheritDoc}
     */
    @Override
    public void authorize(List<X509Certificate> signingCertificateTrustChain,
                          X509Certificate signingCertificate,
                          UserMessageDTO userMessageDTO,
                          SecurityProfileDTO securityProfileDTO,
                          UserMessagePmodeData userMessagePmodeData) throws AuthorizationException {

        final String senderPartyName = userMessagePmodeData.getPartyName();
        authorizeCertificateOfParty(signingCertificate, securityProfileDTO, senderPartyName);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The certificate must be the one of the party the user message was sent to. It is checked the way the certificate
     * of the sender of a user message is checked, with that party in the place of the sender.
     */
    @Override
    public void authorizeSignalSender(List<X509Certificate> signingCertificateTrustChain,
                                      X509Certificate signingCertificate,
                                      UserMessageDTO sentUserMessageDTO,
                                      SecurityProfileDTO securityProfileDTO,
                                      UserMessagePmodeData userMessagePmodeData) throws AuthorizationException {
        final String signalSenderPartyName = userMessagePmodeData.getPartyName();
        LOG.debug("Authorizing the sender of a signal: it must be signed with the certificate of party [{}]", signalSenderPartyName);
        authorizeCertificateOfParty(signingCertificate, securityProfileDTO, signalSenderPartyName);
    }

    /**
     * Checks that the signing certificate is the one of the given party, for the security profile the message was
     * signed with.
     *
     * @param signingCertificate the certificate the message was signed with
     * @param securityProfileDTO the security profile of the message
     * @param partyName          the PMode name of the party the certificate must belong to
     * @throws AuthorizationException when the certificate is not the one of the party
     */
    private void authorizeCertificateOfParty(X509Certificate signingCertificate, SecurityProfileDTO securityProfileDTO, String partyName) {
        final SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfileDTO.getCode());
        final String alias = securityProfileService.getCertificateAliasForPurpose(partyName, securityProfileConfiguration, CertificatePurpose.SIGN);
        doAuthorize(signingCertificate, alias, partyName);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void authorize(List<X509Certificate> signingCertificateTrustChain,
                          X509Certificate signingCertificate,
                          PullRequestDTO pullRequestDTO,
                          SecurityProfileDTO securityProfileDTO,
                          PullRequestPmodeData pullRequestPmodeData) throws AuthorizationException {

        LOG.debug("Authorizing pull request with mpc [{}] and mpc name [{}] using Default authorization", pullRequestDTO.getMpc(), pullRequestPmodeData.getMpcName());

        final SecurityProfileConfiguration securityProfileConfiguration;
        try {
            securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfigurationWithRSAAsDefault(securityProfileDTO.getCode());
            Validate.notNull(securityProfileConfiguration, "Security configuration was not found");
        } catch (final SecurityProfileException | PModeException | NullPointerException e) {
            LOG.error("Could not authorize pull request with invalid security profile [{}]", securityProfileDTO, e);
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, "Could not authorize pull context with security profile " + (securityProfileDTO == null ? null : securityProfileDTO.getCode()), e);
        }

        final PullContext pullContext;
        // NOTE: pullContext is never null and always has exactly one initiator.
        // If any inconsistency, an exception is thrown when trying to extract it.
        try {
            pullContext = messageExchangeService.extractPullContextByMpc(pullRequestDTO.getMpc(), securityProfileConfiguration.getSecurityProfile());
        } catch (Exception e) {
            LOG.error("Could not extract pull context for mpc value [{}]", pullRequestDTO.getMpc(), e);
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_OTHER, "Could not extract pull context for mpc " + pullRequestDTO.getMpc(), e);
        }

        LOG.debug("Authorizing pull request with mpc [{}] and initiator [{}] using Default authorization", pullRequestDTO.getMpc(), pullContext.getInitiator().getName());

        final String initiatorName = pullContext.getInitiator().getName();
        String alias = securityProfileService.getCertificateAliasForPurpose(initiatorName, securityProfileConfiguration, CertificatePurpose.SIGN);

        doAuthorize(signingCertificate, alias, initiatorName);
    }

    /**
     * Applies the configured sender authorization checks. Truststore lookup keeps the actual
     * profile/purpose alias; only the subject-match value is adapted for generated dynamic names.
     */
    protected void doAuthorize(X509Certificate signingCertificate, String alias, String senderPartyName) {
        authorizeAgainstTruststoreAlias(signingCertificate, alias);
        authorizeAgainstCertificateSubjectExpression(signingCertificate);
        authorizeAgainstCertificateCNMatch(signingCertificate, getCertificateSubjectMatchValue(senderPartyName, alias));
        authorizeAgainstCertificatePolicyMatch(signingCertificate, alias, senderPartyName);
    }

    /**
     * Selects the value searched for by the existing certificate subject check. Generated dynamic
     * names are local PMode references, not values expected in the remote certificate: for example,
     * PartyId {@code domibus-blue} can have subject {@code CN=domibus-blue}, while its internal name
     * is {@code dyn_disc_domibus-blue_<hash>}. Searching for the generated alias would reject it.
     * <p>
     * Uses the original PartyId only for a dynamic party whose stored name exactly matches the
     * name regenerated from that PartyId/type; a {@code dyn_disc_} prefix alone is insufficient.
     * Keeps the supplied alias for static/legacy parties, an unresolved party, or a disabled check.
     * This changes neither the truststore alias nor the existing case-insensitive substring check
     * against the full subject DN; it does not introduce an exact CN comparison.
     *
     * @param senderPartyName resolved internal PMode name of the sender
     * @param certificateAlias actual alias selected for the sender's security profile and SIGN purpose
     * @return original PartyId for a verified generated dynamic name, otherwise the supplied alias
     */
    private String getCertificateSubjectMatchValue(String senderPartyName, String certificateAlias) {
        if (!BooleanUtils.isTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK))) {
            LOG.debug("Subject check is disabled; retaining alias [{}]", certificateAlias);
            return certificateAlias;
        }
        final Party sender = pModeProvider.getPartyByName(senderPartyName);
        if (sender == null || !sender.isDynamic()) {
            LOG.debug("Retaining configured subject-check value [{}] for sender [{}]", certificateAlias, senderPartyName);
            return certificateAlias;
        }
        for (Identifier identifier : sender.getIdentifiers()) {
            final String partyType = identifier.getPartyIdType() == null ? null : identifier.getPartyIdType().getValue();
            if (StringUtils.equals(senderPartyName, dynamicPartyNameGenerator.generatePartyName(identifier.getPartyId(), partyType))) {
                LOG.debug("Checking certificate subject against PartyId [{}] for generated dynamic party [{}]", identifier.getPartyId(), senderPartyName);
                return identifier.getPartyId();
            }
        }
        LOG.debug("Retaining legacy dynamic party subject-check value [{}]", certificateAlias);
        return certificateAlias;
    }

    protected void authorizeAgainstTruststoreAlias(X509Certificate signingCertificate, String alias) {
        if (!domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_TRUST_VALIDATION_TRUSTSTORE_ALIAS)) {
            LOG.debug("Sender certificate verification is disabled");
            return;
        }

        if (BooleanUtils.isTrue(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY))) {
            LOG.debug("Sender certificate verification is disabled in dynamic discovery mode");
            return;
        }

        LOG.debug("Authorize against certificate extracted based on the alias [{}] from the truststore", alias);
        if (signingCertificate == null) {
            LOG.debug("Signing certificate is not provided.");
            return;
        }
        LOG.debug("Signing certificate: [{}]", signingCertificate);
        try {
            X509Certificate cert = multiDomainCertificateProvider.getCertificateFromTruststore(domainProvider.getCurrentDomain(), alias);
            if (cert == null) {
                LOG.error("Failed to get the certificate based on the partyName [{}]", alias);
                throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, "Could not find the certificate in the truststore");
            }
            LOG.debug("Truststore certificate: [{}]", cert);

            if (!signingCertificate.equals(cert)) {
                String excMessage = "Signing certificate and truststore certificate do not match.";
                excMessage += String.format("Signing certificate: %s", signingCertificate);
                excMessage += String.format("Truststore certificate: %s", cert);
                LOG.error(excMessage);
                throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, excMessage);
            }
        } catch (KeyStoreException e) {
            throw new DomibusCoreException(DomibusCoreErrorCode.DOM_005, "Failed to get certificate from truststore", e);
        }
    }

    public void authorizeAgainstCertificateSubjectExpression(X509Certificate signingCertificate) {
        LOG.debug("Authorize against certificate subject");
        if (signingCertificate == null) {
            LOG.debug("Signing certificate is not provided.");
            return;
        }

        String subject = signingCertificate.getSubjectDN().getName();
        List<String> certSubjectExpressionList = domibusPropertyProvider.getRegexCommaSeparatedProperty(DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION);
        if (certSubjectExpressionList == null || certSubjectExpressionList.isEmpty()) {
            LOG.debug("[{}] is empty, verification is disabled.", DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION);
            return;
        }

        LOG.debug("Property [{}], value [{}]", DOMIBUS_SENDER_TRUST_VALIDATION_EXPRESSION, certSubjectExpressionList);

        boolean noMatchedCertSubjectExpression = certSubjectExpressionList.stream()
                .noneMatch(regex -> regexUtil.matches(regex, subject));

        if (noMatchedCertSubjectExpression) {
            String excMessage = String.format("Certificate subject [%s] does not match the list of regular expressions configured [%s]", subject, certSubjectExpressionList);
            LOG.error(excMessage);
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, excMessage);
        }
    }

    /**
     * Applies the existing optional, case-insensitive substring check against the full subject DN,
     * despite the historical method name mentioning CN. The caller supplies the original PartyId
     * for a verified generated dynamic name, or the certificate alias for static/legacy parties.
     * The supplied value is only a subject-match value here, not a truststore lookup key.
     */
    protected void authorizeAgainstCertificateCNMatch(X509Certificate signingCertificate, String alias) {
        if (!domibusPropertyProvider.getBooleanProperty(DOMIBUS_SENDER_CERTIFICATE_SUBJECT_CHECK)) {
            LOG.debug("Sender alias verification is disabled");
            return;
        }

        LOG.debug("Authorize against certificate CN with alias [{}]", alias);
        if (signingCertificate == null) {
            LOG.debug("Signing certificate is not provided.");
            return;
        }

        if (StringUtils.containsIgnoreCase(signingCertificate.getSubjectDN().getName(), alias)) {
            LOG.info("Sender [{}] is trusted", alias);
            return;
        }
        String excMessage = String.format("Sender alias verification failed. Signing certificate CN does not contain the alias [%s]: %s ", alias, signingCertificate);
        throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, excMessage);
    }

    protected void authorizeAgainstCertificatePolicyMatch(X509Certificate signingCertificate, String alias, String senderPartyName) {

        LOG.debug("Authorize against certificate Policy");
        if (signingCertificate == null) {
            LOG.debug("Signing certificate is not provided.");
            return;
        }

        String propertyValue = trimToEmpty(domibusPropertyProvider.getProperty(DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS));
        if (StringUtils.isBlank(propertyValue)) {
            LOG.debug("[{}] is empty, certificate policy verification is disabled.", DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS);
            return;
        }

        if (BooleanUtils.isFalse(domibusPropertyProvider.getBooleanProperty(DOMIBUS_DYNAMICDISCOVERY_USE_DYNAMIC_DISCOVERY))) {
            LOG.debug("Dynamic discovery is not enabled, [{}] is not applied.", DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS);
            return;
        }

        if (!pModeProvider.isDynamicParty(senderPartyName)) {
            LOG.debug("Sender party [{}] was not discovered dynamically, [{}] is not applied.", senderPartyName, DOMIBUS_SENDER_TRUST_VALIDATION_CERTIFICATE_POLICY_OIDS);
            return;
        }
        // allowed list
        List<String> allowedCertificatePolicyOIDList = Arrays.asList(propertyValue.split("\\s*,\\s*"));
        // certificate list
        List<String> certPolicyList = certificateService.getCertificatePolicyIdentifiers(signingCertificate);
        if (certPolicyList.isEmpty()) {
            String excMessage = String.format("Sender alias verification failed. Signing certificate for the alias [%s] has empty CertificatePolicy extension. Certificate: %s ", alias, signingCertificate);
            throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, excMessage);
        }

        Optional<String> result = certPolicyList.stream().filter(certPolicyOID -> allowedCertificatePolicyOIDList.contains(certPolicyOID)).findFirst();
        if (result.isPresent()) {
            LOG.info("Sender [{}] is trusted with certificate policy [{}]", alias, result.get());
            return;
        }
        String excMessage = String.format("Sender certificate policy verification failed. Signing certificate [%s] does not contain any of the required certificate policies: [%s]", alias, signingCertificate);
        throw new AuthorizationException(AuthorizationError.AUTHORIZATION_REJECTED, excMessage);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getIdentifier() {
        return DEFAULT_IAM_AUTHORIZATION_IDENTIFIER;
    }
}
