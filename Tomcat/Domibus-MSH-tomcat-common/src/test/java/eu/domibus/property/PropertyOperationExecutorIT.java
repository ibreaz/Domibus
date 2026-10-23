package eu.domibus.property;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainTaskException;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.property.PropertyOperationExecutor;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.DomibusMTDomains;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.function.Supplier;

/**
 * Verifies property-operation context and exception contracts through the real domain executor.
 */
public class PropertyOperationExecutorIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PropertyOperationExecutorIT.class);

    @Autowired
    private PropertyOperationExecutor propertyOperationExecutor;

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    public void runnablePreservesAuthenticationAndCallerContext(String scope) {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Domain targetDomain = targetDomain(scope);

        propertyOperationExecutor.execute(targetDomain, () -> assertContext(targetDomain, authentication));

        assertContext(callerDomain, authentication);
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    public void supplierReturnsValueAndPreservesCallerContext(String scope) {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Domain targetDomain = targetDomain(scope);

        String result = propertyOperationExecutor.execute(targetDomain, () -> {
            assertContext(targetDomain, authentication);
            return scope;
        });

        Assertions.assertEquals(scope, result);
        assertContext(callerDomain, authentication);
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    public void propertyFailureRetainsOriginalException(String scope) {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        DomibusPropertyException original = new DomibusPropertyException("IT property operation rejected");

        DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyOperationExecutor.execute(targetDomain(scope), (Runnable) () -> {
                    throw original;
                }));

        LOG.info("Expected property failure in scope [{}]", scope, failure);
        Assertions.assertSame(original, failure);
        assertContext(callerDomain, authentication);
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    public void nestedPropertyFailureIsUnwrappedInBothExecutionPaths(String scope) {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        DomibusPropertyException original = new DomibusPropertyException("IT nested property rejection");
        DomainTaskException wrapped = new DomainTaskException("IT task wrapper", new IllegalStateException(original));

        DomibusPropertyException failure = Assertions.assertThrows(DomibusPropertyException.class,
                () -> propertyOperationExecutor.execute(targetDomain(scope), (Supplier<String>) () -> {
                    throw wrapped;
                }));

        LOG.info("Expected wrapped property failure in scope [{}]", scope, failure);
        Assertions.assertSame(original, failure);
        assertContext(callerDomain, authentication);
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "red", "super"})
    public void nonPropertyFailureKeepsLocalOrDomainTaskExceptionContract(String scope) {
        Domain callerDomain = domainContextProvider.getCurrentDomainSafely();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        IllegalStateException original = new IllegalStateException("IT non-property failure");
        Domain targetDomain = targetDomain(scope);

        RuntimeException failure = Assertions.assertThrows(RuntimeException.class,
                () -> propertyOperationExecutor.execute(targetDomain, (Runnable) () -> {
                    throw original;
                }));

        LOG.info("Expected non-property failure in scope [{}]", scope, failure);
        if (callerDomain.equals(targetDomain)) {
            Assertions.assertSame(original, failure);
        } else {
            Assertions.assertInstanceOf(DomainTaskException.class, failure);
            Assertions.assertSame(original, ExceptionUtils.throwableOfType(failure, IllegalStateException.class));
        }
        assertContext(callerDomain, authentication);
    }

    private Domain targetDomain(String scope) {
        return "super".equals(scope) ? null : DomibusMTDomains.getDomain(scope);
    }

    private void assertContext(Domain expectedDomain, Authentication expectedAuthentication) {
        Assertions.assertEquals(expectedDomain, domainContextProvider.getCurrentDomainSafely());
        Assertions.assertEquals(expectedAuthentication, SecurityContextHolder.getContext().getAuthentication());
    }
}
