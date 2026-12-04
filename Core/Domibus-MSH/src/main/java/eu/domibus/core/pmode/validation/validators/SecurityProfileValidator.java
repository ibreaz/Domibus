package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.LegConfiguration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.core.pmode.validation.PModeValidator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Validates security profile references configured on PMode parties and leg configurations.
 *
 * @author Ion Perpegel
 * @since 6.0
 */
@Component
@Order(15)
public class SecurityProfileValidator implements PModeValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityProfileValidator.class);

    protected final SecurityProfileProvider securityProfileProvider;

    public SecurityProfileValidator(SecurityProfileProvider securityProfileProvider) {
        this.securityProfileProvider = securityProfileProvider;
    }

    @Override
    public List<ValidationIssue> validate(Configuration pMode) {
        if (pMode == null || pMode.getBusinessProcesses() == null) {
            LOG.debug("Configuration or businessProcesses is null, skipping security profile validation.");
            return Collections.emptyList();
        }

        List<ValidationIssue> issues = new ArrayList<>();
        validateParties(pMode.getBusinessProcesses().getParties(), issues);
        validateLegConfigurations(pMode.getBusinessProcesses().getLegConfigurations(), issues);
        return issues;
    }

    protected void validateParties(List<Party> parties, List<ValidationIssue> issues) {
        for (Party party : CollectionUtils.emptyIfNull(parties)) {
            String partySecurityProfile = party.getSecurityProfile();
            if (StringUtils.isBlank(partySecurityProfile)) {
                continue;
            }
            if (securityProfileProvider.areSecurityProfilesDisabled()) {
                issues.add(new ValidationIssue(
                        String.format("Security profile [%s] is configured on party [%s], but security profiles are disabled.",
                                partySecurityProfile, party.getName()),
                        ValidationIssue.Level.WARNING));
            } else if (securityProfileProvider.getSecurityProfileConfiguration(partySecurityProfile) == null) {
                issues.add(new ValidationIssue(
                        String.format("Security profile [%s] of party [%s] is not enabled or not found among configured security profiles.",
                                partySecurityProfile, party.getName()),
                        ValidationIssue.Level.WARNING));
            }
        }
    }

    protected void validateLegConfigurations(Collection<LegConfiguration> legConfigurations, List<ValidationIssue> issues) {
        for (LegConfiguration leg : CollectionUtils.emptyIfNull(legConfigurations)) {
            if (leg.getSecurity() == null) {
                continue;
            }
            String legSecurityProfile = leg.getSecurity().getSecurityProfile();
            if (StringUtils.isNotBlank(legSecurityProfile)) {
                if (securityProfileProvider.getSecurityProfileConfiguration(legSecurityProfile) == null) {
                    issues.add(new ValidationIssue(
                            String.format("Security profile [%s] of leg configuration [%s] is not enabled or not found among configured security profiles.",
                                    legSecurityProfile, leg.getName()),
                            ValidationIssue.Level.WARNING));
                }
            } else if (!securityProfileProvider.areSecurityProfilesDisabled()) {
                issues.add(new ValidationIssue(
                        String.format("Leg configuration [%s] uses security [%s] without a security profile; the default [%s] profile is used for sending unless overridden on the party. For receiving, this leg declares no profile for security-profile matching or validation.",
                                leg.getName(), leg.getSecurity().getName(), SecurityProfile.RSA),
                        ValidationIssue.Level.WARNING));
            }
        }
    }
}
