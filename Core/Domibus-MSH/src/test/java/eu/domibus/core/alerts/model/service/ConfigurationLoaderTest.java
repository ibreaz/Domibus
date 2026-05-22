package eu.domibus.core.alerts.model.service;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.alerts.configuration.common.ConfigurationReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ConfigurationLoaderTest {

    @InjectMocks
    private ConfigurationLoader configurationLoader;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Test
    public void getConfigurationForDomain(@Mock final ConfigurationReader configurationReader, @Mock final Domain domain) {
        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(domain);
        when(configurationReader.readConfiguration()).thenReturn(new Object());
        configurationLoader.getConfiguration(configurationReader);
        configurationLoader.getConfiguration(configurationReader);
        verify(configurationReader).readConfiguration();
    }

    @Test
    public void getConfigurationForSuper(@Mock final ConfigurationReader configurationReader) {

        when(domainContextProvider.getCurrentDomainSafely()).thenReturn(null);

        when(configurationReader.readConfiguration()).thenReturn(new Object());

        configurationLoader.getConfiguration(configurationReader);
        configurationLoader.getConfiguration(configurationReader);
        verify(configurationReader).readConfiguration();
    }
}
