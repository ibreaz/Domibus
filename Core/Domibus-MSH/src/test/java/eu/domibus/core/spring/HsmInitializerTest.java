package eu.domibus.core.spring;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.PropertySource;

import java.security.Provider;
import java.security.Security;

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
            super("", "", "");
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
    @Disabled("EDELIVERY-16641")
    public void registerShouldAddAndConfigureANewProvider(@Mock Security security) {
        Provider provider = new ProviderMock();
//        Security.getProvider(withEqual("AbcProvider"));
//        Security.getProvider(withEqual(HsmInitializer.SUN_PKCS_11));
        Security.addProvider(provider);
        assertFalse(provider.isConfigured());

        Provider actualProvider = hsmInitializer.register("AbcProvider", "some/path");
        assertEquals(provider, actualProvider);
        assertTrue(actualProvider.isConfigured());
    }
}
