package eu.domibus.core.ebms3.ws.security;

import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.core.exception.ConfigurationException;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.binding.soap.interceptor.AbstractSoapInterceptor;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.ws.security.wss4j.PolicyBasedWSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.PolicyBasedWSS4JOutInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JInInterceptor;
import org.apache.cxf.ws.security.wss4j.WSS4JOutInterceptor;
import org.apache.wss4j.common.crypto.ThreadLocalSecurityProvider;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.security.Provider;
import java.security.Security;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE;

/**
 * Selects Bouncy Castle (BC) for supported JCA algorithms during AS4 WS-Security
 * processing, while preserving the relative order of the existing JVM providers.
 * This bean is wired into the AS4 server and external AS4 client interceptor chains,
 * including faults. It should not be registered on the shared CXF bus.
 *
 * <p>Opt in with {@code domibus.security.provider.bouncyCastle.force=true}
 * in the global domibus.properties and restart Domibus. The default is false:
 * this bean then leaves the provider list and AS4 exchange provider untouched.
 * The same property also enables the new explicit BC selections outside AS4.
 * Those paths use provider arguments, not this thread-local proxy. BC registration
 * and explicit BC usage that predates this option remain unchanged.</p>
 *
 * <p>When enabled, there are three separate pieces of state:</p>
 * <ul>
 *     <li>The JVM provider list contains WSS4J's proxy named {@code TLSP}.</li>
 *     <li>{@link #bouncyCastleProvider} is the actual BC implementation supplied on
 *     each AS4 exchange.</li>
 *     <li>WSS4J's internal {@code ThreadLocal<Provider>} holds the delegate for the
 *     current thread. {@link #registeredProxy} is only our lifecycle reference to
 *     the proxy; it is not the thread-local value.</li>
 * </ul>
 *
 * <p>When enabled at startup, {@link #initialize()} installs TLSP first. When Java asks TLSP for
 * an algorithm, it checks its thread-local delegate. With no delegate it returns
 * no service, so Java continues through the remaining providers. With BC bound,
 * it offers BC's service first. Registration and first position alone do not bind BC.</p>
 *
 * <p>For each message, {@link #handleMessage(SoapMessage)} only puts BC on the
 * exchange. CXF's DOM inbound WSS4J interceptor and both its plain and policy-based
 * outbound ending interceptors read that value and check
 * {@link ThreadLocalSecurityProvider#isInstalled()}. Their scope is effectively:</p>
 * <pre>{@code
 * try {
 *     ThreadLocalSecurityProvider.setProvider(exchangeProvider);
 *     processWsSecurity();
 * } finally {
 *     ThreadLocalSecurityProvider.unsetProvider();
 * }
 * }</pre>
 *
 * <p>The scope is per thread, not per calling library. Unrelated synchronous
 * cryptographic work inside a security callback can also select BC. Other threads
 * without a bound delegate, and subsequent lookups after cleanup on this thread,
 * retain normal provider selection. A cryptographic object that has already selected
 * BC keeps that provider when used after the scope ends. Explicitly selecting a
 * provider bypasses TLSP, and algorithms absent from BC can fall back to later
 * providers. This mechanism therefore does not enforce a BC-only policy for every
 * possible cryptographic call.</p>
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@Service("as4SecurityProviderInterceptor")
public class As4SecurityProviderInterceptor extends AbstractSoapInterceptor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(As4SecurityProviderInterceptor.class);

    private static final String THREAD_LOCAL_PROVIDER_NAME = "TLSP";

    /**
     * Reused delegate passed by object, independently of globally registered BC's
     * position. Do not remove {@link eu.domibus.core.spring.BouncyCastleInitializer}:
     * other Domibus code explicitly requests the globally registered provider "BC".
     */
    private Provider bouncyCastleProvider;

    private final DomibusPropertyProvider domibusPropertyProvider;

    /** Ordinary reference to the registered TLSP proxy, used for initialization and shutdown. */
    private Provider registeredProxy;

    /** Whether this bean introduced TLSP, rather than borrowing an existing compatible proxy. */
    private boolean installedProvider;

    /**
     * Runs before inbound and outbound WS-Security so CXF can read the selected
     * provider from the exchange when it opens its security scope.
     *
     * @param domibusPropertyProvider supplies the global opt-in setting at startup
     */
    public As4SecurityProviderInterceptor(DomibusPropertyProvider domibusPropertyProvider) {
        super(Phase.PRE_PROTOCOL);
        this.domibusPropertyProvider = domibusPropertyProvider;
        // Make the exchange provider available before CXF starts WS-Security processing.
        addBefore(WSS4JInInterceptor.class.getName());
        addBefore(PolicyBasedWSS4JInInterceptor.class.getName());
        addBefore(WSS4JOutInterceptor.class.getName());
        addBefore(PolicyBasedWSS4JOutInterceptor.class.getName());
    }

    /**
     * Reads the global opt-in property at startup; disabled instances perform no
     * provider setup. When enabled, installs the JVM-wide proxy once for this bean,
     * without binding a thread delegate. Changing the property requires a restart.
     * The proxy must precede other providers so supported AS4 algorithms reach BC even
     * when globally registered BC has a low priority. Existing providers keep their
     * relative order, although their numerical positions shift when TLSP goes first.
     *
     * @throws ConfigurationException if TLSP is incompatible or cannot be registered first
     */
    @PostConstruct
    public void initialize() {
        if (!Boolean.TRUE.equals(domibusPropertyProvider.getBooleanProperty(DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE))) {
            LOG.info("AS4 thread-local security provider is disabled; set [{}]=true and restart to enable it",
                    DOMIBUS_SECURITY_PROVIDER_BOUNCY_CASTLE_FORCE);
            return;
        }
        // Use the same class lock as WSS4J's static synchronized install/uninstall methods.
        synchronized (ThreadLocalSecurityProvider.class) {
            if (registeredProxy != null) {
                return;
            }
            // Provider names are JVM-wide; static thread-local state belongs to a class
            // and its class loader. A different TLSP class would read a different delegate.
            Provider existingProvider = Security.getProvider(THREAD_LOCAL_PROVIDER_NAME);
            if (existingProvider != null && existingProvider.getClass() != ThreadLocalSecurityProvider.class) {
                throw new ConfigurationException("The TLSP security provider has an incompatible class or class loader; "
                        + "AS4 cannot use this WSS4J thread-local provider");
            }
            try {
                LOG.info("Starting registration of the AS4 thread-local security provider [{}]", THREAD_LOCAL_PROVIDER_NAME);
                bouncyCastleProvider = new BouncyCastleProvider();
                // install() attempts to register a new TLSP at position N,
                // where N is the current provider count (just before the old last provider),
                // and sets WSS4J's internal installed flag. CXF checks this flag before
                // binding the exchange provider. Direct registration alone would not set it.
                // install() neither registers BC nor calls setProvider(bc).
                ThreadLocalSecurityProvider.install();
                // Java keeps an existing provider with the same name and rejects the
                // duplicate. Fetch the actual registered instance, which may be borrowed.
                Provider proxy = Security.getProvider(THREAD_LOCAL_PROVIDER_NAME);
                if (proxy == null) {
                    throw new ConfigurationException("Could not register the AS4 thread-local security provider");
                }
                // TLSP must be consulted first; otherwise an earlier provider can satisfy
                // the request before BC is considered. With no current-thread delegate,
                // TLSP supplies no services and Java continues with the next provider.
                // Move only TLSP, preserving the relative order of BC and all others.
                if (Security.getProviders()[0] != proxy) {
                    LOG.info("Removing the AS4 thread-local security provider [{}] to re-register it at position [1]", THREAD_LOCAL_PROVIDER_NAME);
                    Security.removeProvider(THREAD_LOCAL_PROVIDER_NAME);
                    if (Security.insertProviderAt(proxy, 1) != 1) {
                        throw new ConfigurationException("Could not install the AS4 thread-local security provider first");
                    }
                }
                // Remember identity and ownership for safe cleanup in destroy().
                registeredProxy = proxy;
                installedProvider = existingProvider == null;
                LOG.info("AS4 WS-Security uses Bouncy Castle through the thread-local security provider");
            } catch (SecurityException e) {
                throw new ConfigurationException("Could not configure the AS4 thread-local security provider", e);
            }
        }
    }

    /**
     * Records the delegate for CXF to activate later. Putting it on the exchange does
     * not change this thread's provider selection. CXF owns activation and finally
     * cleanup, so security failures do not leave BC bound to a reused request thread.
     */
    @Override
    public void handleMessage(SoapMessage message) {
        // A disabled instance never registers/borrows TLSP or supplies a delegate.
        if (registeredProxy == null) {
            return;
        }
        // Binding here would extend the scope to other interceptors and potentially TLS.
        message.getExchange().put(Provider.class, bouncyCastleProvider);
    }

    /**
     * Removes an application-owned proxy on shutdown when it is still the registered
     * instance. Borrowed or container-loaded proxies may serve other applications
     * and are left registered. This is separate from per-message delegate cleanup,
     * which CXF performs on the thread that processed WS-Security.
     */
    @PreDestroy
    public void destroy() {
        synchronized (ThreadLocalSecurityProvider.class) {
            // A container-loaded WSS4J provider may be shared with other applications.
            // It has no reference to this application's BC delegate after CXF cleans up.
            if (installedProvider && registeredProxy != null
                    && ThreadLocalSecurityProvider.class.getClassLoader() == As4SecurityProviderInterceptor.class.getClassLoader()
                    && Security.getProvider(THREAD_LOCAL_PROVIDER_NAME) == registeredProxy) {
                ThreadLocalSecurityProvider.uninstall();
                LOG.info("Removed the application-owned AS4 thread-local security provider");
            }
            registeredProxy = null;
            installedProvider = false;
        }
    }
}
