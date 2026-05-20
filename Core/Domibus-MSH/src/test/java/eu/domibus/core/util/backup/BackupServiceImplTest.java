package eu.domibus.core.util.backup;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.DateUtil;
import eu.domibus.configuration.spi.DomibusConfigurationManagerSpi;
import eu.domibus.configuration.spi.DomibusResource;
import eu.domibus.core.configuration.DomibusConfigurationManagerSpiProvider;
import eu.domibus.core.util.DateUtilImpl;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;

import static eu.domibus.core.util.backup.BackupServiceImpl.BACKUP_EXT;
import static eu.domibus.core.util.backup.BackupServiceImpl.BACKUP_FILE_FORMATTER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * @author Ion Perpegel
 * @since 4.1.1
 */
@SuppressWarnings({"unused", "DataFlowIssue"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class BackupServiceImplTest {

    @InjectMocks
    BackupServiceImpl backupService;

    @Mock
    DateUtil dateUtil;

    @InjectMocks
    DateUtilImpl dateUtilImpl;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomainContextProvider domainProvider;


    @Test
    public void testBackupFileName() {
        String timePart = "2019-07-15_23_01_01.111";
        final String originalFileName = "domibus.properties";
        final String parentDirectory = "home";
        when(dateUtil.getCurrentTime(BACKUP_FILE_FORMATTER)).thenReturn(timePart);

        final File originalFile = new File(parentDirectory, originalFileName);
        final File backupFile = backupService.getBackupFile(originalFile);

        assertEquals(originalFileName + BACKUP_EXT + timePart, backupFile.getName());
        assertEquals(parentDirectory, backupFile.getParent());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testTimestampFormatter(@Mock LocalDateTime localDateTime) {
        final String expectedValue = "2019-09-02_15_01_55.123";
        when(localDateTime.format(BACKUP_FILE_FORMATTER)).thenReturn(expectedValue);

        String value = dateUtilImpl.getCurrentTime(BACKUP_FILE_FORMATTER);
        assertEquals(expectedValue, value);
        verify(localDateTime).format(BACKUP_FILE_FORMATTER);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void backupFileInLocation(@Mock Domain currentDomain,
            @Mock DomibusConfigurationManagerSpi domibusConfigurationManagerSpi) throws IOException {
        try (MockedStatic mockStaticDomibusConfigurationManagerSpiProvider = mockStatic(DomibusConfigurationManagerSpiProvider.class)) {
            mockStaticDomibusConfigurationManagerSpiProvider.when(() -> DomibusConfigurationManagerSpiProvider.getConfigurationProvider()).thenAnswer(invocation -> domibusConfigurationManagerSpi);
//            mockStaticDomibusConfigurationManagerSpiProvider.when(() -> DomibusConfigurationManagerSpiProvider.getCustomConfigurationProvider(nullable(String.class))).thenCallRealMethod();
//            mockStaticDomibusConfigurationManagerSpiProvider.when(() -> DomibusConfigurationManagerSpiProvider.doGetConfigurationProvider()).thenCallRealMethod();
            mockStaticDomibusConfigurationManagerSpiProvider.when(() -> DomibusConfigurationManagerSpiProvider.isCustomConfigurationProviderUsed()).thenCallRealMethod();
            File originalFile = new File("testfile");
            String backupLocation = "testfile_backup";
            File backupFile = new File(backupLocation);

            DomibusResource configurationResource = new DomibusResource(backupLocation, backupLocation, backupLocation, null, null, null);

            backupService.backupFileInLocation(configurationResource, backupLocation);
            verify(domibusConfigurationManagerSpi).backupResource(configurationResource, backupLocation);
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void createBackupFileInLocation() throws IOException {
        File originalFile = new File("testfile");
        final String backupLocation = "test_backupFile";
        File backupFile = new File(backupLocation);
        Files.exists(Paths.get(backupLocation).normalize());

        backupService.createBackupFileInLocation(originalFile, backupLocation);
        verify(backupService).getBackupFile(originalFile, backupFile);
    }

    @Test
    public void getBackupFile() {
        String timePart = "2019-07-15_23_01_01.111";
        File originalFile = new File("test_file");
        final String backupLocation = "test_backupFile";
        File backupFile = new File(backupLocation);
        when(dateUtil.getCurrentTime(BACKUP_FILE_FORMATTER)).thenReturn(timePart);
        File newBackupFile = backupService.getBackupFile(originalFile, backupFile);
        assertTrue(newBackupFile.getName().startsWith(originalFile.getName()));
    }
}
