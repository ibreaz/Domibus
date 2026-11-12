package eu.domibus.core.security;

import eu.domibus.api.util.AOPUtil;
import eu.domibus.core.exception.CoreServiceExceptionInterceptor;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/**
 * @author Thomas Dussart
 * @since 4.1
 * <p>
 * Interceptor in charge of converting authentication spi exceptions into crypto exceptions.
 */
@Aspect
@Component
public class AuthorizationServiceInterceptor extends CoreServiceExceptionInterceptor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(AuthorizationServiceInterceptor.class);

    public AuthorizationServiceInterceptor(AOPUtil aopUtil) {
        super(aopUtil);
    }

    @Around(value = "execution(public * eu.domibus.core.security.AuthorizationServiceImpl.*(..))")
    @Override
    public Object intercept(ProceedingJoinPoint joinPoint) throws Throwable {
        Object[] args = joinPoint.getArgs();
        if (LOG.isTraceEnabled()) {
            for (Object arg : args) {
                LOG.trace("Method argument:[{}]", arg);
            }
        }
        return super.intercept(joinPoint);
    }

    @Override
    public Exception convertCoreException(Exception e) {
        return AuthorizationExceptionConverter.toEbMS3Exception(e);
    }

    @Override
    public DomibusLogger getLogger() {
        return LOG;
    }
}
