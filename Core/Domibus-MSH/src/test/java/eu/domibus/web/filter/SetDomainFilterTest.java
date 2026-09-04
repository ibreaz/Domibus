package eu.domibus.web.filter;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.io.IOException;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SetDomainFilterTest {

    @Spy
    @InjectMocks
    SetDomainFilter setDomainFilter;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    AuthUtils authUtils;

    @Test
    public void doFilter(@Mock ServletRequest request, @Mock ServletResponse response,
            @Mock FilterChain chain, @Mock DomibusUserDetailsImpl domibusUserDetails)
            throws IOException, ServletException {

        String domainCode = "default";

        when(authUtils.getUserDetails()).thenReturn(domibusUserDetails);

        doReturn(domainCode).when(setDomainFilter).getDomain(domibusUserDetails);

        setDomainFilter.doFilter(request, response, chain);
        verify(domainContextProvider).setCurrentDomainWithValidation(domainCode);
        verify(chain).doFilter(request, response);
    }

    @Test
    public void getDomain(@Mock DomibusUserDetailsImpl domibusUserDetails) {

        String domainCode = "default";

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);

        when(domibusUserDetails.getDomain()).thenReturn(domainCode);

        String result = setDomainFilter.getDomain(domibusUserDetails);
        Assertions.assertEquals(domainCode, result);
    }
}
