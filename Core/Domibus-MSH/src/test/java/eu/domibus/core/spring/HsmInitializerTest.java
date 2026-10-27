package eu.domibus.core.spring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.MockedStatic;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.PropertySource;

import java.security.Provider;
import java.security.Security;

import static org.mockito.Mockito.mockStatic;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author G. Maier
 * @since 5.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class HsmInitializerTest {
    @Mock
    private PropertySource propertySource;
    @InjectMocks
    private HsmInitializer hsmInitializer;

    private class ProviderMock extends Provider {
        private boolean configured;

        protected ProviderMock() {
            super("AbcProvider", "1.0", "test provider");
            configured = false;
        }

        @Override
        public Provider configure(String configArg) {
            configured = true;
            return this;
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }
    }

    @Test
    public void registerShouldAddAndConfigureANewProvider() {
        ProviderMock provider = new ProviderMock();
        assertFalse(provider.isConfigured());

        try (MockedStatic<Security> mockedSecurity = mockStatic(Security.class)) {
            // no provider registered under the requested name, so the PKCS#11 one is configured
            mockedSecurity.when(() -> Security.getProvider("AbcProvider")).thenReturn(null);
            mockedSecurity.when(() -> Security.getProvider(HsmInitializer.SUN_PKCS_11)).thenReturn(provider);
            mockedSecurity.when(() -> Security.addProvider(provider)).thenReturn(1);

            Provider actualProvider = hsmInitializer.register("AbcProvider", "some/path");

            assertEquals(provider, actualProvider);
            assertTrue(provider.isConfigured());
        }
    }
}
