package eu.domibus.plugin.fs.worker;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomainExtService;
import eu.domibus.ext.services.DomibusPropertyExtService;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static eu.domibus.plugin.fs.worker.FSSendMessagesService.DEFAULT_DOMAIN;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSDomainServiceTest {

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected FSPluginProperties fsPluginProperties;

    @Mock
    protected DomainContextExtService domainContextExtService;

    @InjectMocks
    FSDomainService fsDomainService;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetFSPluginDomainNonMultitenanncy() {

        final String fsPluginDomain = fsDomainService.getFSPluginDomain();
        Assertions.assertEquals(FSSendMessagesService.DEFAULT_DOMAIN, fsPluginDomain);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetFSPluginDomainMultitenanncy() {
        final String mydomain = "mydomain";

        final String fsPluginDomain = fsDomainService.getFSPluginDomain();
        Assertions.assertEquals(mydomain, fsPluginDomain);
    }

    @Test
    public void fsDomainToDomibusDomainNonMultitenancyMode() {
        String fsPluginDomain = "myDomain";
        when(domibusPropertyExtService.isMultiTenantAware()).thenReturn(false);
        when(domainExtService.getDomain("default")).thenReturn(new DomainDTO("default", "default"));

        final DomainDTO domainDTO = fsDomainService.fsDomainToDomibusDomain(fsPluginDomain);
        Assertions.assertEquals(FSSendMessagesService.DEFAULT_DOMAIN, domainDTO.getCode());
        verify(domainExtService, never()).getDomain(fsPluginDomain);
    }

    @Test
    public void fsDomainToDomibusDomainMultitenancyMode() {
        String fsPluginDomain = "myDomain";
        when(domibusPropertyExtService.isMultiTenantAware()).thenReturn(true);
        when(domainExtService.getDomain(fsPluginDomain)).thenReturn(new DomainDTO(fsPluginDomain, fsPluginDomain));

        final DomainDTO domainDTO = fsDomainService.fsDomainToDomibusDomain(fsPluginDomain);
        Assertions.assertEquals(fsPluginDomain, domainDTO.getCode());
        verify(domainExtService, never()).getDomain("default");
    }
}
