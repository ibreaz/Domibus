package eu.domibus.core.security.configuration;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.web.filter.CookieFilter;
import eu.domibus.web.filter.SetDomainFilter;
import eu.domibus.web.header.ServerHeaderWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.builders.WebSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.Http403ForbiddenEntryPoint;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.support.AnnotationConfigContextLoader;

import static org.junit.jupiter.api.Assertions.*;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import java.lang.reflect.Field;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * @author Lucian Furca
 * @since 5.1.11
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(loader = AnnotationConfigContextLoader.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public class AbstractWebSecurityConfigurerAdapterIT {

    @Autowired
    FilterChainProxy springSecurityFilterChain;

    /**
     * Verifies that HeaderWriterFilter is configured to write HTTP security headers eagerly,
     * as a workaround for CVE-2026-22732 (headers not sent on error responses in Spring Security < 6.5.9).
     */
    @Test
    public void configure_shouldSetHeaderWriterFilterEagerly() throws Exception {
        HeaderWriterFilter headerWriterFilter = findHeaderWriterFilter();

        assertNotNull(headerWriterFilter, "HeaderWriterFilter must be present in the security filter chain");

        Field shouldWriteHeadersEagerlyField = HeaderWriterFilter.class.getDeclaredField("shouldWriteHeadersEagerly");
        shouldWriteHeadersEagerlyField.setAccessible(true);
        boolean shouldWriteHeadersEagerly = (boolean) shouldWriteHeadersEagerlyField.get(headerWriterFilter);

        assertTrue(shouldWriteHeadersEagerly, "HeaderWriterFilter must be configured to write headers eagerly (CVE-2026-22732 fix)");
    }

    @Test
    public void configure_shouldWriteSecurityHeadersEagerly() throws Exception {
        HeaderWriterFilter headerWriterFilter = findHeaderWriterFilter();
        assertNotNull(headerWriterFilter, "HeaderWriterFilter must be present in the security filter chain");

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        MockHttpServletResponse response = new MockHttpServletResponse();

        // Simulate a downstream chain that commits the response early (the CVE-2026-22732 scenario)
        FilterChain commitEarlyChain = (req, resp) -> {
            resp.getWriter().write("error body");
            resp.flushBuffer();
        };

        headerWriterFilter.doFilter(request, response, commitEarlyChain);

        assertEquals("DENY", response.getHeader("X-Frame-Options"));
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertNotNull(response.getHeader("X-XSS-Protection"), "X-XSS-Protection header must be present");
        assertTrue(response.getHeader("Content-Security-Policy").startsWith("default-src 'self'"),
                "Content-Security-Policy header must be present");
        assertNotNull(response.getHeader("Server"), "Server header must be present");
    }

    private HeaderWriterFilter findHeaderWriterFilter() {
        for (SecurityFilterChain chain : springSecurityFilterChain.getFilterChains()) {
            for (Filter filter : chain.getFilters()) {
                if (filter instanceof HeaderWriterFilter) {
                    return (HeaderWriterFilter) filter;
                }
            }
        }
        return null;
    }

    @Configuration
    @EnableWebSecurity
    static class TestSecurityConfig extends AbstractWebSecurityConfigurerAdapter {

        @Bean
        public RequestMatcher csrfURLMatcher() {
            return request -> false;
        }

        @Bean
        public SetDomainFilter setDomainFilter() {
            return new SetDomainFilter();
        }

        @Bean
        public Http403ForbiddenEntryPoint http403ForbiddenEntryPoint() {
            return new Http403ForbiddenEntryPoint();
        }

        @Bean
        public CookieFilter cookieFilter() {
            return Mockito.mock(CookieFilter.class);
        }

        @Bean
        public ServerHeaderWriter serverHeaderWriter() {
            return new ServerHeaderWriter();
        }

        @Bean
        public DomibusPropertyProvider domibusPropertyProvider() {
            DomibusPropertyProvider mock = Mockito.mock(DomibusPropertyProvider.class);
            Mockito.when(mock.getBooleanProperty(Mockito.anyString())).thenReturn(false);
            return mock;
        }

        @Bean
        public DomainContextProvider domainContextProvider() {
            return Mockito.mock(DomainContextProvider.class);
        }

        @Bean
        public DomibusConfigurationService domibusConfigurationService() {
            return Mockito.mock(DomibusConfigurationService.class);
        }

        @Bean
        public AuthUtils authUtils() {
            return Mockito.mock(AuthUtils.class);
        }

        @Override
        protected void configureHttpSecurity(HttpSecurity http) throws Exception {
        }

        @Override
        protected void configureWebSecurity(WebSecurity web) throws Exception {
        }

        @Override
        protected void configureAuthenticationManagerBuilder(AuthenticationManagerBuilder auth) throws Exception {
        }
    }
}
