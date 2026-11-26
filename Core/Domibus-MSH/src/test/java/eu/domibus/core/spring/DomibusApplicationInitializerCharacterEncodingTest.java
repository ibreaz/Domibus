package eu.domibus.core.spring;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterRegistration;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author François Gautier
 * @since 6.0
 */
public class DomibusApplicationInitializerCharacterEncodingTest {

    @Test
    public void configureCharacterEncoding_registersUtf8FilterOnTheRestApisOnly() throws Exception {
        ServletContext servletContext = mock(ServletContext.class);
        FilterRegistration.Dynamic registration = mock(FilterRegistration.Dynamic.class);
        when(servletContext.addFilter(eq(DomibusApplicationInitializer.CHARACTER_ENCODING_FILTER_NAME), any(Filter.class))).thenReturn(registration);

        new DomibusApplicationInitializer().configureCharacterEncoding(servletContext);

        ArgumentCaptor<Filter> filterCaptor = ArgumentCaptor.forClass(Filter.class);
        verify(servletContext).addFilter(eq(DomibusApplicationInitializer.CHARACTER_ENCODING_FILTER_NAME), filterCaptor.capture());
        verify(registration).addMappingForUrlPatterns(any(), eq(false), eq("/rest/*"), eq("/ext/*"));

        Filter filter = filterCaptor.getValue();

        MockHttpServletRequest requestWithoutCharset = new MockHttpServletRequest("POST", "/rest/pmode");
        requestWithoutCharset.setContentType("multipart/form-data; boundary=x");
        filter.doFilter(requestWithoutCharset, new MockHttpServletResponse(), new MockFilterChain());
        Assertions.assertEquals(StandardCharsets.UTF_8.name(), requestWithoutCharset.getCharacterEncoding());

        MockHttpServletRequest requestWithCharset = new MockHttpServletRequest("POST", "/rest/pmode");
        requestWithCharset.setCharacterEncoding(StandardCharsets.ISO_8859_1.name());
        filter.doFilter(requestWithCharset, new MockHttpServletResponse(), new MockFilterChain());
        Assertions.assertEquals(StandardCharsets.ISO_8859_1.name(), requestWithCharset.getCharacterEncoding(), "an explicit charset sent by the client must be kept");
    }

    @Test
    public void configureCharacterEncoding_mapsRequestDispatcherOnly() {
        ServletContext servletContext = mock(ServletContext.class);
        FilterRegistration.Dynamic registration = mock(FilterRegistration.Dynamic.class);
        when(servletContext.addFilter(any(String.class), any(Filter.class))).thenReturn(registration);

        new DomibusApplicationInitializer().configureCharacterEncoding(servletContext);

        verify(registration).addMappingForUrlPatterns(eq(EnumSet.of(DispatcherType.REQUEST)), anyBoolean(), eq("/rest/*"), eq("/ext/*"));
    }
}
