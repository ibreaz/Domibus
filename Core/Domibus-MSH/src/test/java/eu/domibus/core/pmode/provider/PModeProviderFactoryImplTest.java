package eu.domibus.core.pmode.provider;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryPModeProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PModeProviderFactoryImplTest {

    @Mock
    ApplicationContext applicationContext;

    @InjectMocks
    PModeProviderFactoryImpl pModeProviderFactory;

    @Test
    public void testCreateDomainPModeProvider(@Mock Domain domain) {
        pModeProviderFactory.createDomainPModeProvider(domain);
        verify(applicationContext).getBean(DynamicDiscoveryPModeProvider.class, domain);
    }
}
