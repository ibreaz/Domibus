package eu.domibus.core.payload.temp;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.commons.io.filefilter.AgeFileFilter;
import org.apache.commons.io.filefilter.IOFileFilter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.lessThan;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TemporaryPayloadServiceImplTest {

    @Spy
    @InjectMocks
    TemporaryPayloadServiceImpl temporaryPayloadService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected DomibusConfigurationService domibusConfigurationService;

    @Test
    public void cleanTemporaryPayloads(@Mock File directory,
            @Mock File file1,
            @Mock Domain domain) {
        final Collection<File> filesToClean = new ArrayList<>();
        filesToClean.add(file1);
        doReturn(filesToClean).when(temporaryPayloadService).getFilesToClean(directory);

        temporaryPayloadService.cleanTemporaryPayloads(directory);
        verify(temporaryPayloadService).deleteFileSafely(file1);

        verify(temporaryPayloadService).deleteFileSafely(any(File.class));
    }

    @Test
    public void deleteFileSafely(@Mock File file) {
        temporaryPayloadService.deleteFileSafely(file);
        verify(file).delete();
    }

    @Test
    public void deleteFileSafelyWhenExceptionIsThrown(@Mock File file) {

        when(file.delete()).thenThrow(new RuntimeException());

        temporaryPayloadService.deleteFileSafely(file);
        verify(file).delete();
    }


    @Test
    public void getRegexFileFilter(@Mock Pattern regexPattern,
            @Mock RegexIOFileFilter regexIOFileFilterBase,
            @Mock Domain domain) {
        try (MockedStatic mockStaticPattern = mockStatic(Pattern.class)) {
            mockStaticPattern.when(() -> Pattern.compile(nullable(String.class))).thenAnswer(invocation -> regexPattern);
//            mockStaticPattern.when(() -> Pattern.CIRangeU(anyInt(), anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.CIRange(anyInt(), anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.Range(anyInt(), anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.SingleU(anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.SingleI(anyInt(), anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.Single(anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.SingleS(anyInt())).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.UNIXDOT()).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.DOT()).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.ALL()).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.HorizWS()).thenCallRealMethod();
//            mockStaticPattern.when(() -> Pattern.VertWS()).thenCallRealMethod();
            mockStaticPattern.when(() -> Pattern.quote(nullable(String.class))).thenCallRealMethod();
            mockStaticPattern.when(() -> Pattern.matches(nullable(String.class), nullable(java.lang.CharSequence.class))).thenCallRealMethod();
            mockStaticPattern.when(() -> Pattern.compile(nullable(String.class), anyInt())).thenCallRealMethod();
            String excludeRegex = "regexExpression";

            RegexIOFileFilter regexIOFileFilter = new RegexIOFileFilter(regexPattern);

            regexIOFileFilter.negate();

            when(domibusPropertyProvider.getProperty(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_EXCLUDE_REGEX)).thenReturn(excludeRegex);

            temporaryPayloadService.getRegexFileFilter();
            verify(domibusPropertyProvider).getProperty(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_EXCLUDE_REGEX);
        }

    }

    @Test
    public void getAgeFileFilter() {
        int expirationThresholdInMinutes = 5000;
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_EXPIRATION)).thenReturn(expirationThresholdInMinutes);

        IOFileFilter ageFileFilter = temporaryPayloadService.getAgeFileFilter();

        Assertions.assertEquals(AgeFileFilter.class, ageFileFilter.getClass());

        Instant cutoffMillis = (Instant) ReflectionTestUtils.getField(ageFileFilter, "cutoffInstant");
        assertThat(cutoffMillis, lessThan(Instant.now()));
    }

    @Test
    public void getTemporaryLocations(@Mock File dir1,
            @Mock File dir2,
            @Mock Domain domain) {
        String directories = "dir1,dir2";
        when(domibusPropertyProvider.getProperty(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_DIRECTORIES)).thenReturn(directories);
        doReturn(dir1).when(temporaryPayloadService).getDirectory("dir1");
        doReturn(dir2).when(temporaryPayloadService).getDirectory("dir2");

        final List<File> temporaryLocations = temporaryPayloadService.getTemporaryLocations();
        Assertions.assertEquals(2, temporaryLocations.size());
        Assertions.assertSame(temporaryLocations.iterator().next(), dir1);
        Assertions.assertSame(temporaryLocations.iterator().next(), dir1);
    }

    @Test
    public void getDirectory(@Mock File directoryFile) {
        String directory = "dir1";
        doReturn(directoryFile).when(temporaryPayloadService).getDirectoryIfExists(directory);

        final File payloadServiceDirectory = temporaryPayloadService.getDirectory(directory);
        Assertions.assertSame(payloadServiceDirectory, directoryFile);
        verify(domibusPropertyProvider, never()).getProperty(anyString());
    }

    @Test
    public void getDirectoryFromDomibusProperties(@Mock File directoryFile, @TempDir Path tempDir) {
        String directory = "dir1";
        String location = tempDir.toString();
        doReturn(null).when(temporaryPayloadService).getDirectoryIfExists(directory);
        when(domibusPropertyProvider.getProperty(directory)).thenReturn(location);
        doReturn(directoryFile).when(temporaryPayloadService).getDirectoryIfExists(location);

        final File payloadServiceDirectory = temporaryPayloadService.getDirectory(directory);
        Assertions.assertSame(payloadServiceDirectory, directoryFile);
    }

    @Test
    public void getDirectoryFromDomibusPropertiesWithRelativeLocation(@TempDir Path configLocation) throws IOException {
        // EDELIVERY-17641: a relative temp location (e.g. in an S3 set-up) is resolved against the Domibus config location
        Path splitDirectory = Files.createDirectories(configLocation.resolve("blue").resolve("split"));
        when(domibusConfigurationService.getConfigLocation()).thenReturn(configLocation.toString());
        when(domibusPropertyProvider.getProperty(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION)).thenReturn("blue/split");

        final File directory = temporaryPayloadService.getDirectory(DOMIBUS_ATTACHMENT_TEMP_STORAGE_LOCATION);

        Assertions.assertEquals(splitDirectory.toFile(), directory);
    }

    @Test
    public void getAbsoluteLocationWithRelativeLocation(@TempDir Path configLocation) {
        when(domibusConfigurationService.getConfigLocation()).thenReturn(configLocation.toString());

        final String absoluteLocation = temporaryPayloadService.getAbsoluteLocation("blue/./split");

        Assertions.assertEquals(configLocation.resolve("blue").resolve("split").toString(), absoluteLocation);
    }

    @Test
    public void getAbsoluteLocationWithAbsoluteLocation(@TempDir Path tempDir) {
        final String location = tempDir.resolve("split").toString();

        Assertions.assertEquals(location, temporaryPayloadService.getAbsoluteLocation(location));
        verify(domibusConfigurationService, never()).getConfigLocation();
    }

    @Test
    public void getAbsoluteLocationWithInvalidLocation() {
        final String invalidLocation = "inva\0lid";

        Assertions.assertEquals(invalidLocation, temporaryPayloadService.getAbsoluteLocation(invalidLocation));
        verify(domibusConfigurationService, never()).getConfigLocation();
    }

    @Test
    public void getAbsoluteLocationWithBlankLocation() {
        Assertions.assertNull(temporaryPayloadService.getAbsoluteLocation(null));
        Assertions.assertEquals(" ", temporaryPayloadService.getAbsoluteLocation(" "));
        verify(domibusConfigurationService, never()).getConfigLocation();
    }

    @Test
    public void getDirectoryIfExists(@TempDir Path tempDir) {
        // an existing directory is returned as-is
        final File result = temporaryPayloadService.getDirectoryIfExists(tempDir.toString());
        Assertions.assertNotNull(result);
    }
}
