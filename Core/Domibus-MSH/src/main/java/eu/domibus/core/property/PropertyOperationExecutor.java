package eu.domibus.core.property;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainTaskException;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.multitenancy.SetAuthRunnable;
import eu.domibus.api.property.DomibusPropertyException;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Executes complete property operations in one domain while preserving their exception contract.
 */
@Service
public class PropertyOperationExecutor {
    private final DomibusTaskExecutor taskExecutor;
    private final PropertyProviderHelper propertyProviderHelper;

    public PropertyOperationExecutor(DomibusTaskExecutor taskExecutor, PropertyProviderHelper propertyProviderHelper) {
        this.taskExecutor = taskExecutor;
        this.propertyProviderHelper = propertyProviderHelper;
    }

    public void execute(Domain domain, Runnable operation) {
        execute(domain, () -> {
            operation.run();
            return null;
        });
    }

    /**
     * Runs validation and mutation in the same context. A null domain selects global/super usage;
     * moving to another domain retains the caller's authentication and property exceptions.
     */
    public <T> T execute(Domain domain, Supplier<T> operation) {
        try {
            if (Objects.equals(domain, propertyProviderHelper.getCurrentDomain())) {
                return operation.get();
            }
            return taskExecutor.submit(new SetAuthRunnable<>(SecurityContextHolder.getContext().getAuthentication(), operation::get), domain);
        } catch (DomainTaskException failure) {
            DomibusPropertyException propertyFailure = ExceptionUtils.throwableOfType(failure, DomibusPropertyException.class);
            if (propertyFailure != null) {
                throw propertyFailure;
            }
            throw failure;
        }
    }
}
