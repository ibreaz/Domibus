package eu.domibus.core.certificate;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.pki.KeystorePersistenceInfo;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.property.encryption.PasswordDecryptionService;
import eu.domibus.core.property.DomibusRawPropertyProvider;
import eu.domibus.core.util.backup.BackupService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * An uploaded store is written to disk and its type, password and location are updated; if updating them fails,
 * the previous file, type and password are put back.
 *
 * @author Ionut Breaz
 * @since 5.2.2
 */
@ExtendWith(MockitoExtension.class)
public class KeyStorePersistenceServiceImplTest {

    private static final String STORE_NAME = "keystore";

    private static final String CURRENT_LOCATION = "/data/domibus/keystores/gateway_keystore.p12";

    private static final String NEW_LOCATION = "/data/domibus/keystores/gateway_keystore_secProf.jks";

    private static final byte[] EXISTING_CONTENT = {7, 8, 9};

    @Mock
    private KeystorePersistenceInfo persistenceInfo;

    private KeyStorePersistenceServiceImpl keyStorePersistenceService;

    private final KeyStoreContentInfo uploadedStore = new KeyStoreContentInfo();

    @BeforeEach
    public void setUp() {
        keyStorePersistenceService = spy(new KeyStorePersistenceServiceImpl(mock(CertificateHelper.class), mock(PasswordDecryptionService.class),
                mock(DomainContextProvider.class), mock(DomibusPropertyProvider.class), mock(DomibusRawPropertyProvider.class), mock(BackupService.class)));
        lenient().doNothing().when(keyStorePersistenceService).doSaveStore(any(), anyString(), any());
        lenient().doNothing().when(keyStorePersistenceService).deleteStoreFile(anyString(), any());

        lenient().when(persistenceInfo.getName()).thenReturn(STORE_NAME);
        when(persistenceInfo.getFileLocation()).thenReturn(CURRENT_LOCATION);
        when(persistenceInfo.getType()).thenReturn("pkcs12");
        when(persistenceInfo.getPassword()).thenReturn("test123");

        uploadedStore.setFileName("gateway_keystore_secProf.jks");
        uploadedStore.setType("jks");
        uploadedStore.setPassword("test1234");
        uploadedStore.setContent(new byte[]{1, 2, 3});
    }

    @Test
    public void saveStore_newFileName_updatesTheLocationAfterTheTypeAndPassword() {
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);

        keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo);

        InOrder inOrder = inOrder(keyStorePersistenceService, persistenceInfo);
        inOrder.verify(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), NEW_LOCATION, persistenceInfo);
        inOrder.verify(persistenceInfo).updateType("jks");
        inOrder.verify(persistenceInfo).updatePassword("test1234");
        inOrder.verify(persistenceInfo).updateFileLocation(NEW_LOCATION);
        verify(keyStorePersistenceService, times(1)).doSaveStore(any(), anyString(), any());
        verify(keyStorePersistenceService, never()).deleteStoreFile(anyString(), any());
    }

    @Test
    public void saveStore_newFileName_locationChangeFails_deletesTheNewFileAndRestoresTypeAndPassword() {
        DomibusCertificateException reloadError = new DomibusCertificateException("reload failed");
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doThrow(reloadError).when(persistenceInfo).updateFileLocation(NEW_LOCATION);

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(reloadError, thrown);
        verify(keyStorePersistenceService).deleteStoreFile(NEW_LOCATION, persistenceInfo);
        verify(persistenceInfo).updateType("pkcs12");
        verify(persistenceInfo).updatePassword("test123");
    }

    @Test
    public void saveStore_newFileName_passwordNotSetBefore_locationChangeFails_restoresThePasswordAsEmpty() {
        when(persistenceInfo.getPassword()).thenReturn(null);
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doThrow(new DomibusCertificateException("reload failed")).when(persistenceInfo).updateFileLocation(NEW_LOCATION);

        Assertions.assertThrows(DomibusCertificateException.class, () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        verify(keyStorePersistenceService).deleteStoreFile(NEW_LOCATION, persistenceInfo);
        verify(persistenceInfo).updatePassword("test1234");
        verify(persistenceInfo).updatePassword("");
        verify(persistenceInfo, never()).updatePassword(null);
    }

    @Test
    public void saveStore_newFileNameOfAnExistingFile_locationChangeFails_putsBackItsContentWithoutDeletingIt() {
        doReturn(true).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doReturn(EXISTING_CONTENT).when(keyStorePersistenceService).getStoreContentFromFile(NEW_LOCATION, STORE_NAME);
        doThrow(new DomibusCertificateException("reload failed")).when(persistenceInfo).updateFileLocation(NEW_LOCATION);

        Assertions.assertThrows(DomibusCertificateException.class, () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        InOrder inOrder = inOrder(keyStorePersistenceService);
        inOrder.verify(keyStorePersistenceService).getStoreContentFromFile(NEW_LOCATION, STORE_NAME);
        inOrder.verify(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), NEW_LOCATION, persistenceInfo);
        inOrder.verify(keyStorePersistenceService).doSaveStore(EXISTING_CONTENT, NEW_LOCATION, persistenceInfo);
        verify(keyStorePersistenceService, never()).deleteStoreFile(anyString(), any());
        verify(persistenceInfo).updateType("pkcs12");
        verify(persistenceInfo).updatePassword("test123");
    }

    @Test
    public void saveStore_sameFileName_overwritesTheCurrentFileAndUpdatesTypeAndPasswordButNotTheLocation() {
        uploadedStore.setFileName("gateway_keystore.p12");
        doReturn(true).when(keyStorePersistenceService).storeFileExists(CURRENT_LOCATION);
        doReturn(EXISTING_CONTENT).when(keyStorePersistenceService).getStoreContentFromFile(CURRENT_LOCATION, STORE_NAME);

        keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo);

        verify(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), CURRENT_LOCATION, persistenceInfo);
        verify(keyStorePersistenceService, never()).doSaveStore(EXISTING_CONTENT, CURRENT_LOCATION, persistenceInfo);
        verify(persistenceInfo).updateType("jks");
        verify(persistenceInfo).updatePassword("test1234");
        verify(persistenceInfo, never()).updateFileLocation(anyString());
    }

    @Test
    public void saveStore_sameFileName_passwordUpdateFails_putsBackThePreviousContentAndType() {
        uploadedStore.setFileName("gateway_keystore.p12");
        DomibusCertificateException updateError = new DomibusCertificateException("update failed");
        doReturn(true).when(keyStorePersistenceService).storeFileExists(CURRENT_LOCATION);
        doReturn(EXISTING_CONTENT).when(keyStorePersistenceService).getStoreContentFromFile(CURRENT_LOCATION, STORE_NAME);
        doThrow(updateError).when(persistenceInfo).updatePassword("test1234");

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(updateError, thrown);
        InOrder inOrder = inOrder(keyStorePersistenceService);
        inOrder.verify(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), CURRENT_LOCATION, persistenceInfo);
        inOrder.verify(keyStorePersistenceService).doSaveStore(EXISTING_CONTENT, CURRENT_LOCATION, persistenceInfo);
        verify(keyStorePersistenceService, never()).deleteStoreFile(anyString(), any());
        verify(persistenceInfo).updateType("pkcs12");
        verify(persistenceInfo).updatePassword("test123");
        verify(persistenceInfo, never()).updateFileLocation(anyString());
    }

    @Test
    public void saveStore_newFileName_deletingTheNewFileFails_stillRestoresTypeAndPasswordAndThrowsTheOriginalError() {
        DomibusCertificateException reloadError = new DomibusCertificateException("reload failed");
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doThrow(reloadError).when(persistenceInfo).updateFileLocation(NEW_LOCATION);
        doThrow(new DomibusCertificateException("delete failed")).when(keyStorePersistenceService).deleteStoreFile(NEW_LOCATION, persistenceInfo);

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(reloadError, thrown);
        verify(persistenceInfo).updateType("pkcs12");
        verify(persistenceInfo).updatePassword("test123");
    }

    @Test
    public void saveStore_newFileNameOfAnExistingFile_puttingBackItsContentFails_stillRestoresTypeAndPasswordAndThrowsTheOriginalError() {
        DomibusCertificateException reloadError = new DomibusCertificateException("reload failed");
        doReturn(true).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doReturn(EXISTING_CONTENT).when(keyStorePersistenceService).getStoreContentFromFile(NEW_LOCATION, STORE_NAME);
        doThrow(reloadError).when(persistenceInfo).updateFileLocation(NEW_LOCATION);
        doThrow(new DomibusCertificateException("write failed")).when(keyStorePersistenceService).doSaveStore(EXISTING_CONTENT, NEW_LOCATION, persistenceInfo);

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(reloadError, thrown);
        verify(persistenceInfo).updateType("pkcs12");
        verify(persistenceInfo).updatePassword("test123");
    }

    @Test
    public void saveStore_newFileName_restoringTheTypeFails_stillRestoresThePasswordAndThrowsTheOriginalError() {
        DomibusCertificateException reloadError = new DomibusCertificateException("reload failed");
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doThrow(reloadError).when(persistenceInfo).updateFileLocation(NEW_LOCATION);
        lenient().doThrow(new DomibusCertificateException("restore failed")).when(persistenceInfo).updateType("pkcs12");

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(reloadError, thrown);
        verify(keyStorePersistenceService).deleteStoreFile(NEW_LOCATION, persistenceInfo);
        verify(persistenceInfo).updatePassword("test123");
    }

    @Test
    public void saveStore_writingTheUploadedFileFails_updatesNoProperty() {
        DomibusCertificateException writeError = new DomibusCertificateException("write failed");
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        doThrow(writeError).when(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), NEW_LOCATION, persistenceInfo);

        DomibusCertificateException thrown = Assertions.assertThrows(DomibusCertificateException.class,
                () -> keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo));

        Assertions.assertSame(writeError, thrown);
        verify(persistenceInfo, never()).updateType(anyString());
        verify(persistenceInfo, never()).updatePassword(anyString());
        verify(persistenceInfo, never()).updateFileLocation(anyString());
        verify(keyStorePersistenceService, never()).deleteStoreFile(anyString(), any());
    }

    @Test
    public void saveStore_typeDiffersOnlyInCase_doesNotUpdateTheType() {
        doReturn(false).when(keyStorePersistenceService).storeFileExists(NEW_LOCATION);
        when(persistenceInfo.getType()).thenReturn("JKS");

        keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo);

        verify(persistenceInfo, never()).updateType(anyString());
        verify(persistenceInfo).updatePassword("test1234");
        verify(persistenceInfo).updateFileLocation(NEW_LOCATION);
    }

    @Test
    public void saveStore_sameFileNameTypeAndPassword_onlyOverwritesTheFile() {
        uploadedStore.setFileName("gateway_keystore.p12");
        uploadedStore.setType("pkcs12");
        uploadedStore.setPassword("test123");
        doReturn(true).when(keyStorePersistenceService).storeFileExists(CURRENT_LOCATION);
        doReturn(EXISTING_CONTENT).when(keyStorePersistenceService).getStoreContentFromFile(CURRENT_LOCATION, STORE_NAME);

        keyStorePersistenceService.saveStore(uploadedStore, persistenceInfo);

        verify(keyStorePersistenceService).doSaveStore(uploadedStore.getContent(), CURRENT_LOCATION, persistenceInfo);
        verify(persistenceInfo, never()).updateType(anyString());
        verify(persistenceInfo, never()).updatePassword(anyString());
        verify(persistenceInfo, never()).updateFileLocation(anyString());
    }
}
