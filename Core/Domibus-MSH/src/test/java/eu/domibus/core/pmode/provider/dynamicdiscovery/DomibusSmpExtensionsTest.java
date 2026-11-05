package eu.domibus.core.pmode.provider.dynamicdiscovery;

import eu.domibus.api.crypto.SecurityProviderService;
import eu.europa.ec.dynamicdiscovery.core.extension.IExtension;
import eu.europa.ec.dynamicdiscovery.core.extension.IObjectReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.AbstractServiceMetadataReader;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis10.OasisSMP10Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.oasis20.OasisSMP20Extension;
import eu.europa.ec.dynamicdiscovery.core.extension.impl.peppol.PeppolSMPExtension;
import eu.europa.ec.dynamicdiscovery.model.SMPServiceGroup;
import eu.europa.ec.dynamicdiscovery.model.SMPServiceMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.xml.namespace.QName;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Verifies provider adaptation preserves the configurable DDC 3.4 extension contract.
 * These tests do not register or reorder JVM security providers.
 *
 * @author Cosmin Baciu
 * @since 5.2.3
 */
@ExtendWith(MockitoExtension.class)
class DomibusSmpExtensionsTest {

    @Mock
    private SecurityProviderService securityProviderService;

    /** The disabled option returns each configured built-in extension without altering it. */
    @ParameterizedTest
    @MethodSource("builtInExtensions")
    void disabledOptionKeepsOriginalExtension(IExtension original, QName metadataName, QName groupName) {
        DomibusSmpExtensions domibusSmpExtensions = new DomibusSmpExtensions(securityProviderService);

        assertSame(original, domibusSmpExtensions.withSecurityProvider(original));
        verify(securityProviderService, never()).getProvider();
    }

    /** Only metadata certificate parsing changes; discovery settings and group readers are retained. */
    @ParameterizedTest
    @MethodSource("builtInExtensions")
    void forcedSelectionPreservesConfiguredExtensionBehavior(IExtension original, QName metadataName, QName groupName) {
        when(securityProviderService.isBouncyCastleSelectionForced()).thenReturn(true);
        DomibusSmpExtensions domibusSmpExtensions = new DomibusSmpExtensions(securityProviderService);

        IExtension adapted = domibusSmpExtensions.withSecurityProvider(original);

        assertNotSame(original, adapted);
        assertSame(original.lookupServices(), adapted.lookupServices());
        assertEquals(original.contextPath(), adapted.contextPath());
        assertEquals(original.subContextPath(), adapted.subContextPath());
        assertEquals(original.getExtensionIdentifier(), adapted.getExtensionIdentifier());
        assertTrue(adapted.handles(metadataName, SMPServiceMetadata.class));
        assertSame(original.getParser(groupName, SMPServiceGroup.class), adapted.getParser(groupName, SMPServiceGroup.class));
        IObjectReader<?, ?> originalReader = original.getParser(metadataName, SMPServiceMetadata.class);
        IObjectReader<?, ?> adaptedReader = adapted.getParser(metadataName, SMPServiceMetadata.class);
        assertNotSame(originalReader, adaptedReader);
        AbstractServiceMetadataReader<?> metadataReader = (AbstractServiceMetadataReader<?>) adaptedReader;
        assertTrue(metadataReader.isIgnoreInvalidServices());
        verify(securityProviderService, never()).getProvider();
    }

    /** Configured third-party extensions retain their own implementation when BC is forced. */
    @Test
    void forcedSelectionKeepsCustomExtension() {
        when(securityProviderService.isBouncyCastleSelectionForced()).thenReturn(true);
        DomibusSmpExtensions domibusSmpExtensions = new DomibusSmpExtensions(securityProviderService);
        IExtension customExtension = mock(IExtension.class);

        assertSame(customExtension, domibusSmpExtensions.withSecurityProvider(customExtension));
        verifyNoInteractions(customExtension);
    }

    /** A custom subclass is not replaced by the standard library metadata parser. */
    @Test
    void forcedSelectionKeepsCustomBuiltInSubclass() {
        when(securityProviderService.isBouncyCastleSelectionForced()).thenReturn(true);
        DomibusSmpExtensions domibusSmpExtensions = new DomibusSmpExtensions(securityProviderService);
        PeppolSMPExtension customExtension = new PeppolSMPExtension() {
        };

        assertSame(customExtension, domibusSmpExtensions.withSecurityProvider(customExtension));
    }

    /** Creates all supported built-ins with non-default services, paths and invalid-service handling. */
    private static Stream<Arguments> builtInExtensions() {
        PeppolSMPExtension peppol = new PeppolSMPExtension.Builder()
                .addNaptrServices("custom:peppol", "fallback:peppol")
                .contextPath("/custom-peppol")
                .subContextPath("/custom-services")
                .ignoreInvalidServices(true)
                .build();
        OasisSMP10Extension oasis10 = new OasisSMP10Extension.Builder()
                .addNaptrServices("custom:oasis10", "fallback:oasis10")
                .contextPath("/custom-oasis10")
                .subContextPath("/custom-services")
                .ignoreInvalidServices(true)
                .build();
        OasisSMP20Extension oasis20 = new OasisSMP20Extension.Builder()
                .addNaptrServices("custom:oasis20", "fallback:oasis20")
                .contextPath("/custom-oasis20")
                .subContextPath("/custom-services")
                .ignoreInvalidServices(true)
                .build();
        QName peppolMetadata = new QName(PeppolSMPExtension.NAMESPACE, "SignedServiceMetadata");
        QName peppolGroup = new QName(PeppolSMPExtension.NAMESPACE, "ServiceGroup");
        QName oasis10Metadata = new QName(OasisSMP10Extension.NAMESPACE, "SignedServiceMetadata");
        QName oasis10Group = new QName(OasisSMP10Extension.NAMESPACE, "ServiceGroup");
        QName oasis20Metadata = new QName("http://docs.oasis-open.org/bdxr/ns/SMP/2/ServiceMetadata", "ServiceMetadata");
        QName oasis20Group = new QName("http://docs.oasis-open.org/bdxr/ns/SMP/2/ServiceGroup", "ServiceGroup");
        return Stream.of(
                Arguments.of(peppol, peppolMetadata, peppolGroup),
                Arguments.of(oasis10, oasis10Metadata, oasis10Group),
                Arguments.of(oasis20, oasis20Metadata, oasis20Group));
    }
}
