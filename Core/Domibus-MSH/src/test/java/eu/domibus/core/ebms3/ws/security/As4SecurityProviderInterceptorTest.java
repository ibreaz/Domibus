package eu.domibus.core.ebms3.ws.security;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.exception.ConfigurationException;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.Soap12;
import org.apache.cxf.binding.soap.SoapVersion;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.phase.PhaseInterceptor;
import org.apache.cxf.ws.policy.AssertionInfoMap;
import org.apache.cxf.ws.security.SecurityConstants;
import org.apache.cxf.ws.security.wss4j.PolicyBasedWSS4JOutInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.apache.wss4j.common.crypto.ThreadLocalSecurityProvider;
import org.apache.wss4j.dom.engine.WSSConfig;
import org.apache.wss4j.dom.handler.WSHandlerConstants;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.MessageDigest;
import java.security.Provider;
import java.security.Security;
import java.security.Signature;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies the actual CXF/WSS4J provider scopes, cleanup and JCA implementations.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
public class As4SecurityProviderInterceptorTest {

    private Provider[] originalProviders;

    private boolean originallyInstalled;

    private Provider[] providersBeforeInstall;

    private List<String> defaultProviders;

    private As4SecurityProviderInterceptor as4SecurityProviderInterceptor;

    private DomibusPropertyProvider domibusPropertyProvider;

    /** Initializes WSS4J before saving the provider baseline used by each test. */
    @BeforeAll
    public static void initializeWss4j() {
        WSSConfig.init();
    }

    /** Creates an enabled interceptor with BC after the platform providers. */
    @BeforeEach
    public void setUp() throws Exception {
        originalProviders = Security.getProviders();
        originallyInstalled = ThreadLocalSecurityProvider.isInstalled();
        ThreadLocalSecurityProvider.unsetProvider();
        ThreadLocalSecurityProvider.uninstall();
        Security.removeProvider("BC");
        // Reproduce BC below the JDK providers, independently of the developer's JVM.
        Security.addProvider(new BouncyCastleProvider());
        providersBeforeInstall = Security.getProviders();
        defaultProviders = selectedProviders();
        domibusPropertyProvider = mock(DomibusPropertyProvider.class);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE)).thenReturn(true);
        as4SecurityProviderInterceptor = new As4SecurityProviderInterceptor(domibusPropertyProvider);
        as4SecurityProviderInterceptor.initialize();
    }

    /** Restores the original provider list and WSS4J installation flag after each test. */
    @AfterEach
    public void restoreProviders() {
        ThreadLocalSecurityProvider.unsetProvider();
        as4SecurityProviderInterceptor.destroy();
        ThreadLocalSecurityProvider.uninstall();
        if (originallyInstalled) {
            ThreadLocalSecurityProvider.install();
        }
        for (Provider provider : Security.getProviders()) {
            Security.removeProvider(provider.getName());
        }
        for (Provider provider : originalProviders) {
            Security.addProvider(provider);
        }
    }

    /** Checks that disabling the option preserves provider selection and the JVM provider list. */
    @Test
    public void disabledDoesNotInstallProxyOrSelectBc() throws Exception {
        disableInterceptor();
        as4SecurityProviderInterceptor.initialize();
        assertNull(Security.getProvider("TLSP"));
        assertFalse(ThreadLocalSecurityProvider.isInstalled());
        assertNull(prepare(new SoapMessage(Soap12.getInstance())).getExchange().get(Provider.class));
        boolean[] observed = {false};
        new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor().handleMessage(outboundProbe(() -> {
            try {
                assertEquals(defaultProviders, selectedProviders());
                observed[0] = true;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }));
        assertTrue(observed[0]);
        as4SecurityProviderInterceptor.destroy();
        assertArrayEquals(providersBeforeInstall, Security.getProviders());
    }

    /** Checks that a disabled instance does not take ownership of existing provider state. */
    @Test
    public void disabledLeavesExistingProxyAndExchangeProviderUntouched() {
        disableInterceptor();
        ThreadLocalSecurityProvider.install();
        Provider[] before = Security.getProviders();
        as4SecurityProviderInterceptor.initialize();
        SoapMessage message = new SoapMessage(Soap12.getInstance());
        message.setExchange(new ExchangeImpl());
        Provider existingDelegate = Security.getProvider("SUN");
        message.getExchange().put(Provider.class, existingDelegate);
        as4SecurityProviderInterceptor.handleMessage(message);
        assertSame(existingDelegate, message.getExchange().get(Provider.class));
        as4SecurityProviderInterceptor.destroy();
        assertArrayEquals(before, Security.getProviders());
        assertTrue(ThreadLocalSecurityProvider.isInstalled());
    }

    /** Checks that disabled instances do not inspect or reject an unrelated proxy. */
    @Test
    public void disabledIgnoresIncompatibleProxy() {
        disableInterceptor();
        Security.addProvider(new Provider("TLSP", "1.0", "Incompatible provider") {
        });
        Provider[] before = Security.getProviders();
        as4SecurityProviderInterceptor.initialize();
        assertNull(prepare(new SoapMessage(Soap12.getInstance())).getExchange().get(Provider.class));
        as4SecurityProviderInterceptor.destroy();
        assertArrayEquals(before, Security.getProviders());
        assertFalse(ThreadLocalSecurityProvider.isInstalled());
    }

    /** Replaces the enabled fixture with a disabled instance after releasing its proxy. */
    private void disableInterceptor() {
        as4SecurityProviderInterceptor.destroy();
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE)).thenReturn(false);
        as4SecurityProviderInterceptor = new As4SecurityProviderInterceptor(domibusPropertyProvider);
    }

    /** Checks proxy placement, idempotent initialization and normal selection outside WS-Security. */
    @Test
    public void preservesExistingProviderOrderAndUnscopedSelection() throws Exception {
        Provider[] providers = Security.getProviders();
        assertEquals("TLSP", providers[0].getName());
        assertArrayEquals(providersBeforeInstall, Arrays.copyOfRange(providers, 1, providers.length));
        assertEquals(defaultProviders, selectedProviders());
        as4SecurityProviderInterceptor.initialize();
        assertArrayEquals(providers, Security.getProviders());
    }

    /** Checks that recording the exchange provider alone does not activate thread-local selection. */
    @Test
    public void attachingProviderDoesNotActivateIt() throws Exception {
        SoapMessage first = prepare(new SoapMessage(Soap12.getInstance()));
        SoapMessage second = prepare(new SoapMessage(Soap12.getInstance()));
        assertEquals("BC", first.getExchange().get(Provider.class).getName());
        assertSame(first.getExchange().get(Provider.class), second.getExchange().get(Provider.class));
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks that the real outbound security scope selects BC and clears its delegate. */
    @Test
    public void outboundSecurityUsesBcAndCleansUpOnSuccess() throws Exception {
        boolean[] observed = {false};
        SoapMessage message = outboundProbe(() -> {
            assertBcSelected();
            observed[0] = true;
        });
        new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor().handleMessage(message);
        assertTrue(observed[0]);
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks that an outbound security failure still clears the thread-local delegate. */
    @Test
    public void outboundSecurityCleansUpOnFailure() throws Exception {
        Fault failure = new Fault(new IllegalStateException("test security failure"));
        SoapMessage message = outboundProbe(() -> {
            assertBcSelected();
            throw failure;
        });
        try {
            new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor().handleMessage(message);
            fail("Expected the security failure");
        } catch (Fault actual) {
            assertSame(failure, actual);
        }
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks the plain outbound interceptor used by security profiles selects BC and clears it on return. */
    @Test
    public void profileBasedOutboundSecurityUsesBcAndCleansUpOnSuccess() throws Exception {
        boolean[] observed = {false};
        SoapMessage message = new SoapMessage(Soap12.getInstance()) {
            @Override
            public SoapVersion getVersion() {
                assertBcSelected();
                observed[0] = true;
                return super.getVersion();
            }
        };
        prepare(message);
        // An empty action list exercises the real scope without needing signing fixtures.
        message.put(WSHandlerConstants.HANDLER_ACTIONS, Collections.emptyList());
        PhaseInterceptor<SoapMessage> ending = new WSS4JOutInterceptor().createEndingInterceptor();

        ending.handleMessage(message);

        assertTrue(observed[0]);
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks the plain outbound security scope clears its delegate when processing fails. */
    @Test
    public void profileBasedOutboundSecurityCleansUpOnFailure() throws Exception {
        Fault failure = new Fault(new IllegalStateException("test profile security failure"));
        SoapMessage message = new SoapMessage(Soap12.getInstance()) {
            @Override
            public SoapVersion getVersion() {
                assertBcSelected();
                throw failure;
            }
        };
        prepare(message);
        PhaseInterceptor<SoapMessage> ending = new WSS4JOutInterceptor().createEndingInterceptor();

        Fault actual = assertThrows(Fault.class, () -> ending.handleMessage(message));

        assertSame(failure, actual);
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks BC selection and cleanup when the real inbound security interceptor fails. */
    @Test
    public void inboundSecurityUsesBcAndCleansUpOnFailure() throws Exception {
        Fault failure = new Fault(new IllegalStateException("test inbound security failure"));
        SoapMessage message = prepare(new SoapMessage(Soap12.getInstance()) {
            @Override
            public Object getContextualProperty(String key) {
                if (SecurityConstants.VALIDATE_TOKEN.equals(key)) {
                    assertBcSelected();
                    throw failure;
                }
                return super.getContextualProperty(key);
            }
        });
        try {
            new WSS4JInInterceptor().handleMessage(message);
            fail("Expected the security failure");
        } catch (Fault actual) {
            assertSame(failure, actual);
        }
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks that a separate thread retains default selection while WS-Security uses BC. */
    @Test
    public void concurrentNonAs4ThreadKeepsDefaultProviders() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            SoapMessage message = outboundProbe(() -> {
                assertBcSelected();
                try {
                    assertEquals(defaultProviders, executor.submit(this::selectedProviders).get(10, TimeUnit.SECONDS));
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor().handleMessage(message);
            assertEquals(defaultProviders, selectedProviders());
        } finally {
            executor.shutdownNow();
        }
    }

    /** Checks the delayed attachment cipher retains its selected provider after the scope closes. */
    @Test
    public void attachmentCipherRetainsBcWhenInitializedAfterSecurityScope() throws Exception {
        Cipher[] delayedCipher = new Cipher[1];
        SoapMessage message = outboundProbe(() -> {
            try {
                delayedCipher[0] = Cipher.getInstance("AES/GCM/NoPadding");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor().handleMessage(message);
        SecretKey key = KeyGenerator.getInstance("AES").generateKey();
        GCMParameterSpec parameters = new GCMParameterSpec(128, new byte[12]);
        delayedCipher[0].init(Cipher.ENCRYPT_MODE, key, parameters);
        assertEquals("BC", delayedCipher[0].getProvider().getName());
        byte[] plaintext = {1, 2, 3, 4};
        byte[] ciphertext = delayedCipher[0].doFinal(plaintext);
        Cipher decrypt = Cipher.getInstance("AES/GCM/NoPadding");
        decrypt.init(Cipher.DECRYPT_MODE, key, parameters);
        assertArrayEquals(plaintext, decrypt.doFinal(ciphertext));
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks that the exchange delegate works independently of global BC registration. */
    @Test
    public void delegateDoesNotRequireGloballyRegisteredBc() throws Exception {
        Security.removeProvider("BC");
        new PolicyBasedWSS4JOutInterceptor().createEndingInterceptor()
                .handleMessage(outboundProbe(this::assertBcSelected));
        assertNull(Security.getProvider("BC"));
        assertEquals(defaultProviders, selectedProviders());
    }

    /** Checks that shutdown removes the proxy installed by this application. */
    @Test
    public void removesOwnedProxyAtShutdown() {
        as4SecurityProviderInterceptor.destroy();
        assertNull(Security.getProvider("TLSP"));
        assertFalse(ThreadLocalSecurityProvider.isInstalled());
        assertArrayEquals(providersBeforeInstall, Security.getProviders());
    }

    /** Checks that shutdown preserves a proxy borrowed from another owner. */
    @Test
    public void leavesBorrowedProxyRegisteredAtShutdown() {
        as4SecurityProviderInterceptor.destroy();
        ThreadLocalSecurityProvider.install();
        Provider existing = Security.getProvider("TLSP");
        as4SecurityProviderInterceptor.initialize();
        as4SecurityProviderInterceptor.destroy();
        assertSame(existing, Security.getProvider("TLSP"));
        assertTrue(ThreadLocalSecurityProvider.isInstalled());
    }

    /** Checks that a conflicting provider name fails initialization without replacing that provider. */
    @Test
    public void rejectsIncompatibleProxyInsteadOfSilentlyIgnoringBc() {
        as4SecurityProviderInterceptor.destroy();
        Provider conflicting = new Provider("TLSP", "1.0", "Incompatible provider") {
        };
        Security.addProvider(conflicting);
        try {
            as4SecurityProviderInterceptor.initialize();
            fail("Expected an incompatible-provider configuration error");
        } catch (ConfigurationException expected) {
            assertSame(conflicting, Security.getProvider("TLSP"));
        }
    }

    /** Attaches a fresh exchange and records the provider without activating its thread-local scope. */
    private SoapMessage prepare(SoapMessage message) {
        message.setExchange(new ExchangeImpl());
        as4SecurityProviderInterceptor.handleMessage(message);
        return message;
    }

    /** Runs an observation inside the real outbound security scope without requiring a message policy. */
    private SoapMessage outboundProbe(Runnable observation) {
        return prepare(new SoapMessage(Soap12.getInstance()) {
            @Override
            public <T> T get(Class<T> key) {
                if (key == AssertionInfoMap.class) {
                    // This lookup is inside the real CXF security scope. With no
                    // policy the interceptor returns normally after the observation.
                    observation.run();
                }
                return super.get(key);
            }
        });
    }

    /** Returns the selected JCA providers for representative AS4 cryptographic operations. */
    private List<String> selectedProviders() throws Exception {
        return Arrays.asList(
                MessageDigest.getInstance("SHA-256").getProvider().getName(),
                Signature.getInstance("SHA256withRSA").getProvider().getName(),
                Cipher.getInstance("AES/GCM/NoPadding").getProvider().getName(),
                Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding").getProvider().getName(),
                KeyGenerator.getInstance("AES").getProvider().getName());
    }

    /** Checks that each representative AS4 operation selects BC inside the current security scope. */
    private void assertBcSelected() {
        try {
            assertEquals(Arrays.asList("BC", "BC", "BC", "BC", "BC"), selectedProviders());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
