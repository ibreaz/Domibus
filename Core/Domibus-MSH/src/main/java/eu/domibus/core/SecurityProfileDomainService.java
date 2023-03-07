package eu.domibus.core;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.core.crypto.SecurityProfileAliasConfiguration;
import eu.domibus.core.crypto.SecurityProfileValidatorService;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.apache.wss4j.common.crypto.Merlin;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;

@Service
public class SecurityProfileDomainService {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityProfileDomainService.class);

    protected Domain domain;
    protected SecurityProfileValidatorService securityProfileValidatorService;

    protected final DomainContextProvider domainProvider;

    protected final DomibusPropertyProvider domibusPropertyProvider;

    private List<SecurityProfileAliasConfiguration> securityProfileAliasConfigurations = new ArrayList<>();

    public SecurityProfileDomainService(SecurityProfileValidatorService securityProfileValidatorService, DomainContextProvider domainProvider, DomibusPropertyProvider domibusPropertyProvider) {
        this.securityProfileValidatorService = securityProfileValidatorService;
        this.domainProvider = domainProvider;
        this.domibusPropertyProvider = domibusPropertyProvider;

        domain = domainProvider.getCurrentDomain();
    }

    public List<SecurityProfileAliasConfiguration> createSecurityProfileAliasConfigurations() {
        securityProfileAliasConfigurations.clear();

        //without Security Profiles
        boolean legacySingleAliasKeystore  = securityProfileValidatorService.isLegacySingleAliasKeystoreDefined();
        if (legacySingleAliasKeystore) {
            addSecurityProfileAliasConfiguration(DOMIBUS_SECURITY_KEY_PRIVATE_ALIAS, DOMIBUS_SECURITY_KEY_PRIVATE_PASSWORD, null);
        }

        //RSA Profile
        addSecurityProfileAliasConfiguration(DOMIBUS_SECURITY_KEY_PRIVATE_RSA_SIGN_ALIAS, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_SIGN_PASSWORD, SecurityProfile.RSA);
        addSecurityProfileAliasConfiguration(DOMIBUS_SECURITY_KEY_PRIVATE_RSA_DECRYPT_ALIAS, DOMIBUS_SECURITY_KEY_PRIVATE_RSA_DECRYPT_PASSWORD, SecurityProfile.RSA);

        //ECC Profile
        addSecurityProfileAliasConfiguration(DOMIBUS_SECURITY_KEY_PRIVATE_ECC_SIGN_ALIAS, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_SIGN_PASSWORD, SecurityProfile.ECC);
        addSecurityProfileAliasConfiguration(DOMIBUS_SECURITY_KEY_PRIVATE_ECC_DECRYPT_ALIAS, DOMIBUS_SECURITY_KEY_PRIVATE_ECC_DECRYPT_PASSWORD, SecurityProfile.ECC);

        if (legacySingleAliasKeystore && securityProfileAliasConfigurations.size() > 1) {
            LOG.error("Both legacy single keystore alias and security profiles are defined for domain [{}]. Please define only legacy single keystore alias" +
                    " or security profiles.", domain);

            throw new ConfigurationException("Both legacy single keystore alias and security profiles are defined for domain: " + domain);
        }

        if (securityProfileAliasConfigurations.size() == 0) {
            throw new ConfigurationException("No keystore alias defined for domain: " + domain);
        }

        LOG.debug("Created security profile alias configurations for domain [{}]", domain);

        return securityProfileAliasConfigurations;
    }

    private void addSecurityProfileAliasConfiguration(String aliasProperty, String passwordProperty, SecurityProfile securityProfile) {
        final String aliasValue = domibusPropertyProvider.getProperty(domain, aliasProperty);
        final String passwordValue = domibusPropertyProvider.getProperty(domain, passwordProperty);

        String aliasDescription = StringUtils.substringBefore(StringUtils.substringAfter(aliasProperty, "key.private."), "alias=");

        if (StringUtils.isNotBlank(aliasValue) && StringUtils.isBlank(passwordValue)) {
            String message = String.format("The private key password corresponding to the alias=[%s] was not set for domain [%s]: ", aliasValue, domain);
            throw new ConfigurationException(message);
        }

        checkIfAliasIsDuplicated(aliasValue, aliasDescription);

        if (StringUtils.isNotBlank(aliasValue)) {
            SecurityProfileAliasConfiguration profileAliasConfiguration = new SecurityProfileAliasConfiguration(aliasValue, passwordValue, new Merlin(), securityProfile, aliasDescription);
            securityProfileAliasConfigurations.add(profileAliasConfiguration);
        }
    }

    private void checkIfAliasIsDuplicated(String aliasValue, String aliasDescription) {
        Optional<SecurityProfileAliasConfiguration> existing = securityProfileAliasConfigurations.stream()
                .filter(configuration -> configuration.getAlias().equalsIgnoreCase(aliasValue))
                .findFirst();
        if (existing.isPresent()) {
            String message = getDuplicateErrorMessage(aliasValue, aliasDescription, existing.get());
            throw new ConfigurationException(message);
        }
    }

    private String getDuplicateErrorMessage(String aliasValue, String aliasDescription, SecurityProfileAliasConfiguration profileConfiguration) {
        if (securityProfileValidatorService.isLegacySingleAliasKeystoreDefined()) {
            return String.format("Both legacy single keystore alias [%s] and security profile alias [%s] for [%s] are defined for domain: [%s]",
                    aliasValue, profileConfiguration.getAlias(), aliasDescription, domain);
        }
        return String.format("Keystore alias [%s] for [%s] already used on domain [%s] for [%s]. All RSA and ECC aliases (decrypt, sign) must be different from each other.",
                aliasValue, aliasDescription, domain, profileConfiguration.getDescription());
    }
}
