package eu.domibus.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.spi.FilterReply;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

/**
 * JUnit for {@link DomibusLoggerDomainFilter} class
 *
 * @author Catalin Enache
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
public class DomibusLoggerDomainFilterTest {

    DomibusLoggerDomainFilter domibusLoggerDomainFilter;

    @Mock
    ILoggingEvent iLoggingEvent;

    @BeforeEach
    public void setUp() {
        domibusLoggerDomainFilter = new DomibusLoggerDomainFilter();
    }

    @Test
    public void testDecide_NoDomainConfigured_NoMdcDomain_FilterMatch() {
        Map<String, String> mdcPropertyMap = new HashMap<>();
        mdcPropertyMap.put(DomibusLoggerDomainFilter.MDC_DOMAIN_KEY, null);

        domibusLoggerDomainFilter.setDomain(null);
        domibusLoggerDomainFilter.setOnMatch("NEUTRAL");
        domibusLoggerDomainFilter.setOnMismatch("DENY");

        when(iLoggingEvent.getMDCPropertyMap()).thenReturn(mdcPropertyMap);

        Assertions.assertEquals(FilterReply.NEUTRAL, domibusLoggerDomainFilter.decide(iLoggingEvent));
    }

    @Test
    public void testDecide_NoDomainConfigured_ExistsMdcDomain_FilterMismatch() {
        Map<String, String> mdcPropertyMap = new HashMap<>();
        mdcPropertyMap.put(DomibusLoggerDomainFilter.MDC_DOMAIN_KEY, "default");

        domibusLoggerDomainFilter.setDomain(null);
        domibusLoggerDomainFilter.setOnMatch("ACCEPT");
        domibusLoggerDomainFilter.setOnMismatch("NEUTRAL");

        when(iLoggingEvent.getMDCPropertyMap()).thenReturn(mdcPropertyMap);

        Assertions.assertEquals(FilterReply.NEUTRAL, domibusLoggerDomainFilter.decide(iLoggingEvent));
    }

    @Test
    public void testDecide_DomainConfigured_ExistsMdcDomain_FilterMismatch() {
        Map<String, String> mdcMap = new HashMap<>();
        mdcMap.put(DomibusLoggerDomainFilter.MDC_DOMAIN_KEY, "taxud");

        domibusLoggerDomainFilter.setDomain("default");
        domibusLoggerDomainFilter.setOnMatch("DENY");
        domibusLoggerDomainFilter.setOnMismatch("ACCEPT");

        when(iLoggingEvent.getMDCPropertyMap()).thenReturn(mdcMap);

        Assertions.assertEquals(FilterReply.ACCEPT, domibusLoggerDomainFilter.decide(iLoggingEvent));
    }

}
