package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pki.SecurityProfileProvider;
import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.common.model.configuration.Party;
import eu.domibus.common.model.configuration.PartyConfiguration;
import eu.domibus.common.model.configuration.Security;
import eu.domibus.core.pmode.validation.PModeValidator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * @author Cosmin Baciu
 * @since 5.2
 * <p>
 * Validates the security configuration
 *
 */
@Component
@Order(11)
public class SecurityValidator implements PModeValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(SecurityValidator.class);

    protected SecurityProfileProvider securityProfileProvider;

    public SecurityValidator(SecurityProfileProvider securityProfileProvider) {
        this.securityProfileProvider = securityProfileProvider;
    }

    @Override
    public List<ValidationIssue> validate(Configuration pMode) {
        List<ValidationIssue> issues = new ArrayList<>();

        final Set<Security> securities = pMode.getBusinessProcesses().getSecurities();
        if (CollectionUtils.isEmpty(securities)) {
            LOG.debug("Nothing to validate: No securities found in the PMode");
            return issues;
        }
        securities.forEach(security -> {
            final String securityProfile = security.getSecurityProfile();
            final SecurityProfileConfiguration securityProfileConfiguration = securityProfileProvider.getSecurityProfileConfiguration(securityProfile);
            if(securityProfileConfiguration == null) {
                issues.add(new ValidationIssue("The security profile[" + securityProfile + "] configured on the Security element [" + security.getName() + "] is not configured in Domibus", ValidationIssue.Level.ERROR));
            }
        });


        return issues;
    }

}
