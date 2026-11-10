package eu.domibus.core.spring;

import eu.domibus.core.property.DomibusPropertyProviderImpl;
import eu.domibus.core.property.PropertyUtils;
import eu.domibus.core.security.configuration.SecurityInternalAuthProviderCondition;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.session.jdbc.config.annotation.SpringSessionDataSource;
import org.springframework.session.jdbc.config.annotation.web.http.EnableJdbcHttpSession;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_SESSION_DATABASE_UNIQUE_NAME;

/**
 * Configures Spring Session JDBC storage, sliding session inactivity timeout, and session cookie attributes
 * for the Admin Console HTTP session.
 *
 * @author Ion Perpegel
 * @since 5.0
 */
@Configuration
@Conditional(SecurityInternalAuthProviderCondition.class)
public class DomibusSessionConfiguration {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusSessionConfiguration.class);

    public static final String SESSION_COOKIE_NAME = "JSESSIONID";

    @Autowired
    protected DomibusPropertyProviderImpl domibusPropertyProvider;

    @Bean
    @SpringSessionDataSource
    public EmbeddedDatabase dataSource() {
        boolean generateUniqueName = domibusPropertyProvider.getBooleanProperty(DOMIBUS_UI_SESSION_DATABASE_UNIQUE_NAME);
        LOG.info("Generate unique name for the H2 database: [{}]", generateUniqueName);

        return new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .addScript("org/springframework/session/jdbc/schema-h2.sql")
                .generateUniqueName(generateUniqueName)//for IT tests this flag is true to avoid SPRING_SESSION DB table already exists error
                .build();
    }

    /**
     * Applies the {@code domibus.ui.session.timeout} property (in minutes) as the server-side
     * sliding inactivity timeout on {@link JdbcIndexedSessionRepository}.
     * <p>
     * {@link EnableJdbcHttpSession#maxInactiveIntervalInSeconds()} only accepts a compile-time constant,
     * so this customizer configures the repository at runtime from Domibus properties. Each authenticated
     * request updates the session's last accessed time and extends its expiration window.
     */
    @Bean
    public SessionRepositoryCustomizer<JdbcIndexedSessionRepository> sessionRepositoryCustomizer() {
        return sessionRepository -> {
            int timeout = domibusPropertyProvider.getIntegerProperty(DOMIBUS_UI_SESSION_TIMEOUT);
            if (timeout <= 0) {
                LOG.info("Session timeout should be positive, not [{}].", timeout);
                return;
            }

            sessionRepository.setDefaultMaxInactiveInterval(timeout * 60);
            LOG.info("Session timeout set to [{}] minutes.", timeout);
        };
    }

    /**
     * Configures the {@code JSESSIONID} cookie serializer.
     * <p>
     * {@code cookieMaxAge} is intentionally left at its default ({@code -1}, browser session cookie)
     * because Spring Session writes the session cookie only when a session is created, not on subsequent
     * requests; setting a positive {@code Max-Age} would expire the cookie at a fixed time after login
     * even while the user is active.
     */
    @Bean
    public CookieSerializer cookieSerializer() {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();

        setName(serializer);
        setSecure(serializer);
        setSameSite(serializer);
        setJvmRoute(serializer);

        return serializer;
    }

    private void setSameSite(DefaultCookieSerializer serializer) {
        String propertyValue = domibusPropertyProvider.getProperty(DOMIBUS_UI_SESSION_SAME_SITE);
        serializer.setSameSite(propertyValue);
    }

    private void setName(DefaultCookieSerializer serializer) {
        serializer.setCookieName(SESSION_COOKIE_NAME);
        LOG.info("Session cookie name set to [{}].", SESSION_COOKIE_NAME);
    }

    private void setSecure(DefaultCookieSerializer serializer) {
        Boolean secure = domibusPropertyProvider.getBooleanProperty(DOMIBUS_UI_SESSION_SECURE);
        serializer.setUseSecureCookie(secure);
        LOG.info("Session secure set to [{}].", secure);
    }

    private void setJvmRoute(DefaultCookieSerializer serializer) {
        String jvmRoute = domibusPropertyProvider.getProperty(DOMIBUS_UI_SESSION_JVMROUTE);
        if(StringUtils.isNotBlank(jvmRoute)) {
            LOG.info("Session JVM route property set to [{}]: parsing its actual value...", jvmRoute);
            String jvmRouteValue = parseJvmRoutePropertyValue(jvmRoute);

            LOG.info("Parsed JVM actual route value [{}]", jvmRouteValue);
            serializer.setJvmRoute(jvmRouteValue);

            LOG.info("Disable Base64 encoding of the session cookie to prevent encoding the jvmRoute");
            serializer.setUseBase64Encoding(false);
        }
    }

    private String parseJvmRoutePropertyValue(String jvmRoute) {
        String propertyValue = PropertyUtils.getPropertyValue(jvmRoute);
        if (StringUtils.isNotBlank(propertyValue)) {
            return propertyValue;
        }

        LOG.debug("No system environment variables nor system properties found matching the name of [{}]: treating itself as the actual value", jvmRoute);
        return jvmRoute;
    }
}
