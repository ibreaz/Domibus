package eu.domibus.core.encryption;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.payload.encryption.PayloadEncryptionService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordEncryptionService;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class EncryptionServiceImplTest {

    @Mock
    protected PayloadEncryptionService payloadEncryptionService;

    @Mock
    protected PasswordEncryptionService passwordEncryptionService;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    protected DomainService domainService;

    @InjectMocks
    EncryptionServiceImpl encryptionService;

    @Test
    void isAnyEncryptionActiveWithGeneralEncryptionActive() {

        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE)).thenReturn(true);

        assertTrue(encryptionService.isAnyEncryptionActive());
    }

    @Test
    void isAnyEncryptionActiveWithOneDomainActive() {
        List<Domain> domains = new ArrayList<>();
        Domain domain = new Domain();
        domains.add(domain);
        when(domibusPropertyProvider.getBooleanProperty(DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE)).thenReturn(false);
        when(domainService.getDomains()).thenReturn(domains);
        when(domibusPropertyProvider.getBooleanProperty(domain, DOMIBUS_PASSWORD_ENCRYPTION_ACTIVE)).thenReturn(true);

        assertTrue(encryptionService.isAnyEncryptionActive());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void handleEncryption() {

        when(encryptionService.isAnyEncryptionActive()).thenReturn(true);

        encryptionService.initEncryption();
        verify(encryptionService).doHandleEncryption();
        verify(encryptionService).doHandleEncryption();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    void handleEncryption_not() {

        when(encryptionService.isAnyEncryptionActive()).thenReturn(false);

        encryptionService.initEncryption();
        verify(encryptionService, never()).doHandleEncryption();
    }

}
