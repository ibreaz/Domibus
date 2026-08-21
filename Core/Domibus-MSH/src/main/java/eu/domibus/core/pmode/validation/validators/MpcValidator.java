package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.pmode.provider.RetentionPModeHelper;
import eu.domibus.core.pmode.validation.PModeValidator;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * @author François Gautier
 * @since 5.2
 */
@Component
@Order(14)
public class MpcValidator implements PModeValidator {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MpcValidator.class);

    @Override
    public List<ValidationIssue> validate(Configuration configuration) {
        if (configuration == null || configuration.getMpcs() == null) {
            LOG.debug("Configuration or MPCs are null, skipping MPC validation.");
            return Collections.emptyList();
        }
        List<String> mpcDeprecated = new ArrayList<>();
        configuration.getMpcs().forEach(mpc -> {
            if (RetentionPModeHelper.isDeprecatedConfigEnabled(mpc.getRetentionSent(), mpc.getRetentionSentFailure(), mpc.getRetentionSentSuccess())) {
                mpcDeprecated.add(mpc.getName());
            }
        });

        if (mpcDeprecated.isEmpty()) {
            LOG.debug("No MPCs with deprecated retention_sent configuration found.");
            return Collections.emptyList();
        }
        return List.of(getValidationIssue(mpcDeprecated));
    }

    private static ValidationIssue getValidationIssue(List<String> mpcNames) {
        return new ValidationIssue("MPC " + mpcNames + " Deprecated Pmode configuration: 'retention_sent' is used for both success and failure cases. Replaced by the use of 'retention_sent_success' and 'retention_sent_failure'.", ValidationIssue.Level.WARNING);
    }
}
