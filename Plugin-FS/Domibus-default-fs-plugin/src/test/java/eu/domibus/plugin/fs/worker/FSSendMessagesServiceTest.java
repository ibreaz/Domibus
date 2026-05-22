package eu.domibus.plugin.fs.worker;


import eu.domibus.ext.services.DomainContextExtService;
import eu.domibus.ext.services.DomibusConfigurationExtService;
import eu.domibus.ext.services.JMSExtService;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.fs.*;
import eu.domibus.plugin.fs.ebms3.UserMessage;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import org.apache.commons.io.IOUtils;
import org.apache.commons.vfs2.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Qualifier;

import jakarta.jms.Queue;
import jakarta.xml.bind.JAXBException;
import javax.xml.stream.XMLStreamException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import static eu.domibus.plugin.fs.worker.FSSendMessagesService.METADATA_FILE_NAME;
import static org.mockito.Mockito.*;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno, Catalin Enache
 */
@Disabled("Enable with EDELIVERY-15352")
@ExtendWith(MockitoExtension.class)
public class FSSendMessagesServiceTest {

    @InjectMocks
    private FSSendMessagesService instance;

    @Mock
    private FSPluginProperties fsPluginProperties;

    @Mock
    private FSPluginImpl backendFSPlugin;

    @Mock
    private FSFilesManager fsFilesManager;

    @Mock
    private DomibusConfigurationExtService domibusConfigurationExtService;

    @Mock
    private FSDomainService fsDomainService;

    @Mock
    private JMSExtService jmsExtService;

    @Mock
    private DomainContextExtService domainContextExtService;

    @Mock
    @Qualifier("fsPluginSendQueue")
    private Queue fsPluginSendQueue;

    @Mock
    protected FSXMLHelper fsxmlHelper;

    @Mock
    protected FSFileNameHelper fsFileNameHelper;

    @Mock
    private FSProcessFileService fsProcessFileService;

    @Mock
    FSErrorMessageHelper fsErrorMessageHelper;

    @Mock
    FSAuthenticationService fsAuthenticationService;

    private FileObject rootDir;
    private FileObject outgoingFolder;
    private FileObject contentFile;
    private FileObject metadataFile;

    private UserMessage metadata;

    @BeforeEach
    public void setUp() throws IOException, JAXBException {
        String location = "ram:///FSSendMessagesServiceTest";

        FileSystemManager fsManager = VFS.getManager();
        rootDir = fsManager.resolveFile(location);
        rootDir.createFolder();

        outgoingFolder = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER);
        outgoingFolder.createFolder();

        metadata = FSTestHelper.getUserMessage(this.getClass(), "testSendMessages_metadata.xml");

        try (InputStream testMetadata = FSTestHelper.getTestResource(this.getClass(), "testSendMessages_metadata.xml")) {
            metadataFile = outgoingFolder.resolveFile("metadata.xml");
            metadataFile.createFile();
            FileContent metadataFileContent = metadataFile.getContent();
            IOUtils.copy(testMetadata, metadataFileContent.getOutputStream());
            metadataFile.close();
        }

        try (InputStream testContent = FSTestHelper.getTestResource(this.getClass(), "testSendMessages_content.xml")) {
            contentFile = outgoingFolder.resolveFile("content.xml");
            contentFile.createFile();
            FileContent contentFileContent = contentFile.getContent();
            IOUtils.copy(testContent, contentFileContent.getOutputStream());
            contentFile.close();
        }
    }

    @AfterEach
    public void tearDown() throws FileSystemException {
        rootDir.close();
        outgoingFolder.close();
    }

    @Test
    public void test_SendMessages_Root_Domain1() {
        final String domain0 = FSSendMessagesService.DEFAULT_DOMAIN;
        when(fsDomainService.getFSPluginDomain()).thenReturn(domain0);
        BooleanSupplier shouldStop = () -> false;

        //tested method
        instance.sendMessages(shouldStop);
        verify(fsAuthenticationService).authenticateForDomain(anyString());

        verify(instance).sendMessages(domain0, shouldStop);

        verifyNoMoreInteractions(fsAuthenticationService, instance);
    }

    @Test
    public void testSendMessages_RootDomain_NoMultitenancy() throws FileSystemException, FSSetUpException {
        final String domain = null;
        when(fsFilesManager.setUpFileSystem(domain)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        when(instance.canReadFileSafely(any(FileObject.class), anyString())).thenReturn(true);

        //tested method
        instance.sendMessages(() -> false);

        org.mockito.ArgumentCaptor<FileObject> fileActualCaptor = org.mockito.ArgumentCaptor.forClass(FileObject.class);
InOrder inOrder = inOrder(fsAuthenticationService, instance);
inOrder.verify(fsAuthenticationService).authenticateForDomain(domain);
inOrder.verify(instance).enqueueProcessableFile(fileActualCaptor.capture());
Assertions.assertEquals(contentFile, fileActualCaptor.getValue());
    }

    @Test
    public void test_SendMessages_RootDomain_Multitenancy() throws FileSystemException, FSSetUpException {
        final String domainDefault = FSSendMessagesService.DEFAULT_DOMAIN;
        when(fsFilesManager.setUpFileSystem(domainDefault)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        when(instance.canReadFileSafely(any(FileObject.class), anyString())).thenReturn(true);

        //tested method
        instance.sendMessages(domainDefault, () -> false);

        org.mockito.ArgumentCaptor<FileObject> fileActualCaptor = org.mockito.ArgumentCaptor.forClass(FileObject.class);
InOrder inOrder = inOrder(fsAuthenticationService, instance);
inOrder.verify(fsAuthenticationService).authenticateForDomain(anyString());
inOrder.verify(instance).enqueueProcessableFile(fileActualCaptor.capture());
Assertions.assertEquals(contentFile, fileActualCaptor.getValue());
    }

    @Test
    public void testSendMessages_Domain1() throws MessagingProcessingException, FileSystemException {
        final String domain1 = "DOMAIN1";
        when(fsFilesManager.setUpFileSystem(domain1)).thenReturn(rootDir);
        when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        when(instance.canReadFileSafely(any(FileObject.class), anyString())).thenReturn(true);

        instance.sendMessages(domain1, () -> false);

        org.mockito.ArgumentCaptor<FileObject> fileActualCaptor = org.mockito.ArgumentCaptor.forClass(FileObject.class);
verify(fsAuthenticationService).authenticateForDomain(anyString());
verify(instance).enqueueProcessableFile(fileActualCaptor.capture());
Assertions.assertEquals(contentFile, fileActualCaptor.getValue());
    }

    @Test
    public void testSendMessages_Domain1_BadConfiguration() throws FileSystemException, FSSetUpException {
        final String domain1 = "DOMAIN1";
        when(fsFilesManager.setUpFileSystem("DOMAIN1")).thenThrow(new FSSetUpException("Test-forced exception"));

        instance.sendMessages(domain1, () -> false);
        verify(fsAuthenticationService).authenticateForDomain(anyString());
        verify(instance, atMost(0)).enqueueProcessableFile(any(FileObject.class));
    }

    @Test
    public void testCanReadFileSafely() {
        String domain = "domain1";
        when(instance.checkSizeChangedRecently(contentFile, domain)).thenReturn(false);
        when(instance.checkTimestampChangedRecently(contentFile, domain)).thenReturn(false);
        when(instance.checkHasWriteLock(contentFile)).thenReturn(false);

        //tested method
        boolean actualRes = instance.canReadFileSafely(contentFile, domain);

        Assertions.assertTrue(actualRes);
    }

    @Test
    public void testCanReadFileSafelyFalse() {
        String domain = "domain1";
        when(instance.checkSizeChangedRecently(contentFile, domain)).thenReturn(false);
        when(instance.checkTimestampChangedRecently(contentFile, domain)).thenReturn(true);

        //tested method
        boolean actualRes = instance.canReadFileSafely(contentFile, domain);

        Assertions.assertFalse(actualRes);
    }

    @Test
    public void testCheckSizeChangedRecently_RecentFile_SameSize(final @Mock FileObject contentFile2) throws FileSystemException {
        final String domain = "default";
        final String fileName = "ram:///FSSendMessagesServiceTest/OUT/content.xml2";
        long fileSize = 1234;
        long currentTime = new Date().getTime();
        instance.observedFilesInfo.put(fileName, new FileInfo(fileSize, currentTime, domain));

        //tested method
        boolean actualRes = instance.checkSizeChangedRecently(contentFile2, domain);
        Assertions.assertTrue(actualRes);

    }

    @Test
    public void testCheckSizeChangedRecently_OldFile_SameSize(final @Mock FileObject contentFile2) throws FileSystemException {
        final String domain = "default";
        final String fileName = "ram:///FSSendMessagesServiceTest/OUT/content.xml2";
        long fileSize = 1234;
        long currentTime = new Date().getTime();
        instance.observedFilesInfo.put(fileName, new FileInfo(fileSize, currentTime - 500, domain));

        //tested method
        boolean actualRes = instance.checkSizeChangedRecently(contentFile2, domain);
        Assertions.assertFalse(actualRes);

    }

    @Test
    public void testCheckTimestampChangedRecently_RecentFile(final @Mock FileObject contentFile2) throws FileSystemException {
        final String domain = "default";


        //tested method
        boolean actualRes = instance.checkTimestampChangedRecently(contentFile2, domain);
        Assertions.assertTrue(actualRes);
    }

    @Test
    public void testCheckTimestampChangedRecently_OldFile(final @Mock FileObject contentFile2) throws FileSystemException {
        final String domain = "default";


        //tested method
        boolean actualRes = instance.checkTimestampChangedRecently(contentFile2, domain);
        Assertions.assertFalse(actualRes);
    }

    @Test
    public void testCheckHasWriteLock() throws InterruptedException, FileSystemException {
        final String domain = "default";
        //tested method
        boolean actualRes = instance.checkHasWriteLock(contentFile);
        Assertions.assertTrue(actualRes);
    }

    @Test
    public void testClearObservedFiles() {
        final String domain = "default";
        final String fileName = "ram:///FSSendMessagesServiceTest/OUT/content.xml2";
        long fileSize = 1234;
        long currentTime = new Date().getTime();
        instance.observedFilesInfo.put(fileName, new FileInfo(fileSize, currentTime - 800, domain));
        when(fsPluginProperties.getSendDelay(domain)).thenReturn(100);
        when(fsPluginProperties.getSendWorkerInterval(domain)).thenReturn(300);

        //tested method
        instance.clearObservedFiles(domain);
        Assertions.assertEquals(0, instance.observedFilesInfo.size());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processFileSafelyWithJAXBExceptionTest(@Mock FileObject processableFile) throws MessagingProcessingException, IOException, JAXBException, XMLStreamException {
        String domain = "default";
//        when(fsProcessFileService.processFile(processableFile, domain)).thenThrow(new JAXBException("Invalid metadata file", "DOM_001"));
        when(fsErrorMessageHelper.buildErrorMessage(anyString())).thenReturn(new StringBuilder("test"));

        instance.processFileSafely(processableFile, domain);
        verify(fsFilesManager).handleSendFailedMessage(processableFile, domain, any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processFileSafelyWithMessagingProcessingExceptionTest(@Mock FileObject processableFile) throws MessagingProcessingException, IOException, JAXBException, XMLStreamException {
        String domain = "default";
//        when(fsProcessFileService.processFile(processableFile, domain)).thenThrow(new MessagingProcessingException());
        when(fsErrorMessageHelper.buildErrorMessage(anyString())).thenReturn(new StringBuilder("test"));

        instance.processFileSafely(processableFile, domain);
        verify(fsFilesManager).handleSendFailedMessage(processableFile, domain, any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void processFileSafelyWithRuntimeExceptionTest(@Mock FileObject processableFile) throws MessagingProcessingException, IOException, JAXBException, XMLStreamException {
        String domain = "default";
//        when(fsProcessFileService.processFile(processableFile, domain)).thenThrow(new RuntimeException());
        when(fsErrorMessageHelper.buildErrorMessage(anyString())).thenReturn(new StringBuilder("test"));

        instance.processFileSafely(processableFile, domain);
        verify(fsFilesManager).handleSendFailedMessage(processableFile, domain, any());
    }

    @Test
    public void isMetadata() {
        Assertions.assertTrue(instance.isMetadata(METADATA_FILE_NAME));
        Assertions.assertFalse(instance.isMetadata("non_metadata.xml"));
    }

    @Test
    public void isLocked() {
        List<String> lockedFileNames = Arrays.asList("file1.pdf", "file2.pdf");
        Optional<String> existingFileName = Optional.of("file1.pdf");
        Optional<String> nonExistingFileName = Optional.of("file11.pdf");
        Optional<String> emptyFileName = Optional.empty();

        Assertions.assertTrue(instance.isLocked(lockedFileNames, existingFileName));
        Assertions.assertFalse(instance.isLocked(lockedFileNames, nonExistingFileName));
        Assertions.assertFalse(instance.isLocked(lockedFileNames, emptyFileName));
    }

    @Test
    public void getSendExcludeRegexPattern() {
        final String domainA = "DOMAINA";
        final String domainB = "DOMAINB";
        when(fsPluginProperties.getSendExcludeRegex(domainA)).thenReturn(".*ignoreA.*");
        when(fsPluginProperties.getSendExcludeRegex(domainB)).thenReturn(".*ignoreB.*");

        Optional<Pattern> patternA1 = instance.getSendExcludeRegexPattern(domainA);
        Optional<Pattern> patternA2 = instance.getSendExcludeRegexPattern(domainA);
        Optional<Pattern> patternB1 = instance.getSendExcludeRegexPattern(domainB);
        Assertions.assertTrue(patternA1.isPresent());
        Assertions.assertTrue(patternB1.isPresent());
        Assertions.assertSame(patternA1, patternA2);
        Assertions.assertNotSame(patternA1, patternB1);
    }

    @Test
    public void isExcludedFile() {
        Optional<Pattern> excludeTestPattern = Optional.of(Pattern.compile("(?i).*test.*"));
        Optional<Pattern> noExcludePattern = Optional.empty();
        Assertions.assertTrue(instance.isExcludedFile(Optional.of("test.txt"), excludeTestPattern));
        Assertions.assertTrue(instance.isExcludedFile(Optional.of("Test"), excludeTestPattern));
        Assertions.assertFalse(instance.isExcludedFile(Optional.of("test.txt"), noExcludePattern));
        Assertions.assertFalse(instance.isExcludedFile(Optional.of("Test"), noExcludePattern));
    }

}