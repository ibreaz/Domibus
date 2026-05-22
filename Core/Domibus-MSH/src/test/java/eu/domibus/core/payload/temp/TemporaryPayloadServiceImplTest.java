package eu.domibus.core.payload.temp;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.apache.commons.io.filefilter.AgeFileFilter;
import org.apache.commons.io.filefilter.IOFileFilter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.time.Instant;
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

    @InjectMocks
    TemporaryPayloadServiceImpl temporaryPayloadService;

    @Mock
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Test
    @Disabled("EDELIVERY-16641")
    public void cleanTemporaryPayloads(@Mock File directory,
            @Mock File file1,
            @Mock Domain domain) {
        final Collection<File> filesToClean = new ArrayList<>();
        filesToClean.add(file1);
        when(temporaryPayloadService.getFilesToClean(directory)).thenReturn(filesToClean);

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
    @Disabled("EDELIVERY-16641")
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
    @Disabled("EDELIVERY-16641")
    public void getTemporaryLocations(@Mock File dir1,
            @Mock File dir2,
            @Mock Domain domain) {
        String directories = "dir1,dir2";
        when(domibusPropertyProvider.getProperty(DOMIBUS_PAYLOAD_TEMP_JOB_RETENTION_DIRECTORIES)).thenReturn(directories);
        when(temporaryPayloadService.getDirectory("dir1")).thenReturn(dir1);
        when(temporaryPayloadService.getDirectory("dir2")).thenReturn(dir2);

        final List<File> temporaryLocations = temporaryPayloadService.getTemporaryLocations();
        Assertions.assertEquals(2, temporaryLocations.size());
        Assertions.assertSame(temporaryLocations.iterator().next(), dir1);
        Assertions.assertSame(temporaryLocations.iterator().next(), dir1);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getDirectory(@Mock File directoryFile) {
        String directory = "dir1";
        when(temporaryPayloadService.getDirectoryIfExists(directory)).thenReturn(directoryFile);

        final File payloadServiceDirectory = temporaryPayloadService.getDirectory(directory);
        Assertions.assertSame(payloadServiceDirectory, directoryFile);
        verify(domibusPropertyProvider, never()).getProperty(anyString());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getDirectoryFromDomibusProperties(@Mock File directoryFile) {
        String directory = "dir1";
        when(temporaryPayloadService.getDirectoryIfExists(directory)).thenReturn(null);
        when(domibusPropertyProvider.getProperty(directory)).thenReturn("myprop");
        when(temporaryPayloadService.getDirectoryIfExists("myprop")).thenReturn(directoryFile);

        final File payloadServiceDirectory = temporaryPayloadService.getDirectory(directory);
        Assertions.assertSame(payloadServiceDirectory, directoryFile);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getDirectoryIfExists(@Mock File fileBased) {
        String directory = "dir1";
        File file = new File(directory);

        file.exists();

        final File result = temporaryPayloadService.getDirectoryIfExists(directory);
        Assertions.assertNotNull(result);
    }
}
