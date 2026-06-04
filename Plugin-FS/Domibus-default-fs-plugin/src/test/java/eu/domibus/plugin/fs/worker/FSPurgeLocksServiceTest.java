package eu.domibus.plugin.fs.worker;

import eu.domibus.plugin.fs.FSFileNameHelper;
import eu.domibus.plugin.fs.FSFilesManager;
import eu.domibus.plugin.fs.configuration.FSPluginConfiguration;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.apache.commons.vfs2.FileObject;
import org.apache.commons.vfs2.FileSystemException;
import org.apache.commons.vfs2.FileSystemManager;
import org.apache.commons.vfs2.VFS;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;

import static eu.domibus.plugin.fs.FSFileNameHelper.LOCK_SUFFIX;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Integration-style unit tests for {@link FSPurgeLocksService} using real VFS RAM files/folders
 * and the real {@link FSFileNameHelper} / {@link FSFilesManager} implementations.
 * Only {@link FSDomainService} and {@link FSPluginProperties} are mocked.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class FSPurgeLocksServiceTest {

    // RAM VFS location for all tests
    private static final String LOCATION = "ram:///FSPurgeLocksServiceTest2";
    private static final String DOMAIN   = FSSendMessagesService.DEFAULT_DOMAIN;
    // Files modified > 20 s ago are considered old; "old" fixtures are 60 s old
    private static final int    EXPIRATION_SECONDS = 20;
    private static final long   OLD_AGE_MILLIS     = 60_000L;

    // --- Mocks ---
    @Mock private FSDomainService   fsDomainService;
    @Mock private FSPluginProperties fsPluginProperties;

    // --- Real collaborators (built in setUp) ---
    private FSFileNameHelper  realFsFileNameHelper;
    private FSFilesManager    realFsFilesManager;
    private FSPurgeLocksService fsPurgeLocksService;

    // --- RAM VFS file objects ---
    private FileObject rootDir;
    private FileObject outFolder;
    /** invoice.pdf.lock – 60 s old, no invoice.pdf → orphan */
    private FileObject oldOrphanLockFile;
    /** recent.pdf.lock – just created → age < expiration */
    private FileObject recentLockFile;
    /** plain.txt – 60 s old, no .lock extension */
    private FileObject plainOldFile;

    @BeforeEach
    public void setUp() throws IOException {
        realFsFileNameHelper = new FSFileNameHelper(new FSPluginConfiguration().getStateSuffixes());
        realFsFilesManager   = new FSFilesManager(fsPluginProperties, realFsFileNameHelper);
        fsPurgeLocksService  = new FSPurgeLocksService(
                fsDomainService, realFsFilesManager, realFsFileNameHelper, fsPluginProperties);

        FileSystemManager fsManager = VFS.getManager();
        rootDir   = fsManager.resolveFile(LOCATION);
        rootDir.createFolder();

        outFolder = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER);
        outFolder.createFolder();

        // Old orphan lock file
        oldOrphanLockFile = outFolder.resolveFile("invoice.pdf" + LOCK_SUFFIX);
        oldOrphanLockFile.createFile();
        oldOrphanLockFile.getContent().setLastModifiedTime(System.currentTimeMillis() - OLD_AGE_MILLIS);

        // Recent lock file (age ≈ 0 s < EXPIRATION_SECONDS)
        recentLockFile = outFolder.resolveFile("recent.pdf" + LOCK_SUFFIX);
        recentLockFile.createFile();

        // Old plain non-lock file
        plainOldFile = outFolder.resolveFile("plain.txt");
        plainOldFile.createFile();
        plainOldFile.getContent().setLastModifiedTime(System.currentTimeMillis() - OLD_AGE_MILLIS);
    }

    @AfterEach
    public void tearDown() throws FileSystemException {
        // Delete all RAM VFS content so tests never interfere with each other
        rootDir.deleteAll();
        rootDir.close();
    }

    // -----------------------------------------------------------------------
    // purge()
    // -----------------------------------------------------------------------

    /**
     * purge() must resolve the domain from FSDomainService and forward it to purgeForDomain().
     * Verified indirectly: when expiration = 0 the service exits immediately,
     * confirming the correct domain was passed.
     */
    @Test
    public void testPurge_delegatesToPurgeForDomain() {
        when(fsDomainService.getFSPluginDomain()).thenReturn(DOMAIN);
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(0); // early exit

        fsPurgeLocksService.purge(() -> false);

        verify(fsDomainService).getFSPluginDomain();
        verify(fsPluginProperties).getLocksPurgeExpired(DOMAIN);
    }

    // -----------------------------------------------------------------------
    // purgeForDomain() – early-exit paths
    // -----------------------------------------------------------------------

    /** When expiration limit == 0, the method must return without accessing the file system. */
    @Test
    public void testPurgeForDomain_expirationLimitZero_returnsEarly() throws FileSystemException {
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(0);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        verify(fsPluginProperties, never()).getLocation(any());
        assertTrue(oldOrphanLockFile.exists(),
                "Orphan lock must NOT be deleted when expiration limit is 0");
    }

    /** FSSetUpException (blank location) must be caught silently; no file should be deleted. */
    @Test
    public void testPurgeForDomain_FSSetUpException_isCaughtSilently() throws FileSystemException {
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(""); // blank → FSSetUpException

        assertDoesNotThrow(() -> fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false),
                "FSSetUpException must be swallowed");
        assertTrue(oldOrphanLockFile.exists(),
                "Lock file must remain when setup fails");
    }

    // -----------------------------------------------------------------------
    // purgeForDomain() – normal processing paths
    // -----------------------------------------------------------------------

    /** An old orphan lock file (no matching data file) must be deleted. */
    @Test
    public void testPurgeForDomain_orphanOldLockFile_isDeleted() throws FileSystemException {
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        assertFalse(oldOrphanLockFile.exists(), "Orphan old lock file must be deleted");
        assertTrue(recentLockFile.exists(),     "Recent lock file must be kept");
        assertTrue(plainOldFile.exists(),       "Non-lock file must never be touched");
    }

    /**
     * An old lock file whose data file STILL EXISTS (non-orphan) must NOT be deleted.
     */
    @Test
    public void testPurgeForDomain_nonOrphanOldLockFile_isKept() throws FileSystemException {
        // Create the data file so the lock is considered non-orphan
        FileObject dataFile = outFolder.resolveFile("invoice.pdf");
        dataFile.createFile();

        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        assertTrue(oldOrphanLockFile.exists(), "Non-orphan lock file must NOT be deleted");
        dataFile.close();
    }

    /** A lock file younger than the expiration limit must NOT be deleted. */
    @Test
    public void testPurgeForDomain_recentLockFile_isKept() throws FileSystemException {
        oldOrphanLockFile.delete(); // remove the old one so only the recent lock remains

        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        assertTrue(recentLockFile.exists(), "Recent lock file must NOT be deleted");
    }

    /** A file without a {@code .lock} extension must be completely ignored. */
    @Test
    public void testPurgeForDomain_nonLockFile_ignored() throws FileSystemException {
        oldOrphanLockFile.delete();
        recentLockFile.delete();

        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        assertTrue(plainOldFile.exists(), "Non-lock file must NOT be deleted");
    }

    // -----------------------------------------------------------------------
    // purgeForDomain() – shouldStop
    // -----------------------------------------------------------------------

    /**
     * When shouldStop returns {@code true} on the very first iteration the loop must break
     * and no file must be deleted.
     */
    @Test
    public void testPurgeForDomain_shouldStop_noFilesDeleted() throws FileSystemException {
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> true);  // stop immediately

        assertTrue(oldOrphanLockFile.exists(),
                "Orphan lock must NOT be deleted when shouldStop fires");
    }

    /**
     * A {@code null} shouldStop supplier must be tolerated (null-guard inside the loop);
     * processing must complete normally and the orphan lock must be deleted.
     */
    @Test
    public void testPurgeForDomain_nullShouldStop_orphanDeleted() throws FileSystemException {
        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, null);

        assertFalse(oldOrphanLockFile.exists(),
                "Orphan lock file must be deleted when shouldStop is null");
    }

    // -----------------------------------------------------------------------
    // purgeForDomain() – multiple files / domain forwarding
    // -----------------------------------------------------------------------

    /** All old orphan lock files in the folder must be deleted in a single run. */
    @Test
    public void testPurgeForDomain_multipleOldOrphanLockFiles_allDeleted() throws FileSystemException {
        FileObject secondOldLock = outFolder.resolveFile("report.xml" + LOCK_SUFFIX);
        secondOldLock.createFile();
        secondOldLock.getContent().setLastModifiedTime(System.currentTimeMillis() - OLD_AGE_MILLIS);

        when(fsPluginProperties.getLocksPurgeExpired(DOMAIN)).thenReturn(EXPIRATION_SECONDS);
        when(fsPluginProperties.getLocation(DOMAIN)).thenReturn(LOCATION);

        fsPurgeLocksService.purgeForDomain(DOMAIN, () -> false);

        assertFalse(oldOrphanLockFile.exists(), "First orphan lock must be deleted");
        assertFalse(secondOldLock.exists(),     "Second orphan lock must be deleted");
    }

    /**
     * The domain argument is forwarded verbatim; passing a different domain must call
     * getLocksPurgeExpired with that exact domain.
     */
    @Test
    public void testPurgeForDomain_differentDomain_usesCorrectDomain() {
        final String otherDomain = "DOMAIN1";
        when(fsPluginProperties.getLocksPurgeExpired(otherDomain)).thenReturn(0); // early exit

        fsPurgeLocksService.purgeForDomain(otherDomain, () -> false);

        verify(fsPluginProperties).getLocksPurgeExpired(otherDomain);
        verify(fsPluginProperties, never()).getLocation(any());
    }
}

