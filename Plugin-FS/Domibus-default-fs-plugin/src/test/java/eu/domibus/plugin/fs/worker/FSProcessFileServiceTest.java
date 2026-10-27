package eu.domibus.plugin.fs.worker;

import eu.domibus.plugin.fs.*;
import eu.domibus.plugin.fs.ebms3.ProcessingType;
import eu.domibus.plugin.fs.ebms3.UserMessage;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import eu.domibus.plugin.fs.vfs.FileObjectDataSource;
import org.apache.commons.io.IOUtils;
import org.apache.commons.vfs2.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.activation.DataHandler;
import jakarta.activation.DataSource;
import jakarta.xml.bind.JAXBException;
import java.io.IOException;
import java.io.InputStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
public class FSProcessFileServiceTest {

    @InjectMocks
    @Spy
    FSProcessFileService fsProcessFileService;

    @Mock
    private FSFilesManager fsFilesManager;

    @Mock
    private FSPluginImpl backendFSPlugin;

    @Mock
    private FSPluginProperties fsPluginProperties;

    @Mock
    protected FSXMLHelper fsxmlHelper;

    @Mock
    protected FSFileNameHelper fsFileNameHelper;

    private String domain = null;

    private FileObject rootDir;
    private FileObject outgoingFolder;
    private FileObject contentFile;
    private FileObject metadataFile;
    private FileObject pullMetadataFile;

    private UserMessage metadata;
    private UserMessage pullMetaData;

    @BeforeEach
    public void setUp() throws IOException, JAXBException {
        String location = "ram:///FSProcessFileServiceTest";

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

        pullMetaData=FSTestHelper.getUserMessage(this.getClass(), "testSetMessageInReadyToPull_metadata.xml");

        try (InputStream testMetadata = FSTestHelper.getTestResource(this.getClass(), "testSetMessageInReadyToPull_metadata.xml")) {
            pullMetadataFile = outgoingFolder.resolveFile("metadata.xml");
            pullMetadataFile.createFile();
            FileContent metadataFileContent = metadataFile.getContent();
            IOUtils.copy(testMetadata, metadataFileContent.getOutputStream());
            pullMetadataFile.close();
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
    public void test_processFile_FileExists_Success() throws Exception {
        final String messageId = "3c5558e4-7b6d-11e7-bb31-be2e44b06b34@domibus.eu";

        when(fsPluginProperties.getPayloadId(null)).thenReturn("cid:message");
        when(fsFilesManager.resolveSibling(contentFile, "metadata.xml")).thenReturn(metadataFile);
        doReturn(metadata).when(fsProcessFileService).parseMetadata(any(FileObject.class));
        when(fsFilesManager.getDataHandler(contentFile)).thenReturn(new DataHandler(new FileObjectDataSource(contentFile)));
        when(backendFSPlugin.submit(any(FSMessage.class))).thenReturn(messageId);

        //tested method
        fsProcessFileService.processFile(contentFile, domain);

        ArgumentCaptor<FSMessage> messageCaptor = ArgumentCaptor.forClass(FSMessage.class);
        verify(backendFSPlugin).submit(messageCaptor.capture());
        FSMessage message = messageCaptor.getValue();
        Assertions.assertEquals(1, message.getPayloads().size());
        Assertions.assertEquals(ProcessingType.PUSH, message.getMetadata().getProcessingType());
        FSPayload fsPayload = message.getPayloads().get("cid:message");
        Assertions.assertNotNull(fsPayload);
        Assertions.assertNotNull(fsPayload.getDataHandler());
        Assertions.assertNotNull(message.getMetadata());
        DataSource dataSource = fsPayload.getDataHandler().getDataSource();
        Assertions.assertNotNull(dataSource);
        Assertions.assertEquals("content.xml", dataSource.getName());
        Assertions.assertTrue(
            IOUtils.contentEquals(dataSource.getInputStream(), contentFile.getContent().getInputStream())
        );
        Assertions.assertEquals(metadata, message.getMetadata());
    }

    @Test
    public void test_processFileToPUll_FileExists_Success() throws Exception {
        final String messageId = "3c5558e4-7b6d-11e7-bb31-be2e44b06b34@domibus.eu";

        when(fsPluginProperties.getPayloadId(null)).thenReturn("cid:message");
        when(fsFilesManager.resolveSibling(contentFile, "metadata.xml")).thenReturn(pullMetadataFile);
        doReturn(pullMetaData).when(fsProcessFileService).parseMetadata(any(FileObject.class));
        when(fsFilesManager.getDataHandler(contentFile)).thenReturn(new DataHandler(new FileObjectDataSource(contentFile)));
        when(backendFSPlugin.submit(any(FSMessage.class))).thenReturn(messageId);

        //tested method
        fsProcessFileService.processFile(contentFile, domain);

        ArgumentCaptor<FSMessage> messageCaptor = ArgumentCaptor.forClass(FSMessage.class);
        verify(backendFSPlugin).submit(messageCaptor.capture());
        FSMessage message = messageCaptor.getValue();
        Assertions.assertEquals(1, message.getPayloads().size());
        Assertions.assertEquals(ProcessingType.PULL, message.getMetadata().getProcessingType());
        FSPayload fsPayload = message.getPayloads().get("cid:message");
        Assertions.assertNotNull(fsPayload);
        Assertions.assertNotNull(fsPayload.getDataHandler());
        Assertions.assertNotNull(message.getMetadata());
        DataSource dataSource = fsPayload.getDataHandler().getDataSource();
        Assertions.assertNotNull(dataSource);
        Assertions.assertEquals("content.xml", dataSource.getName());
        Assertions.assertTrue(
            IOUtils.contentEquals(dataSource.getInputStream(), contentFile.getContent().getInputStream())
        );
        Assertions.assertEquals(pullMetaData, message.getMetadata());
    }

    @Test
    public void test_processFile_MetaDataException() throws Exception {
        FileObject processableFile = mock(FileObject.class);
        FileObject metadataFile = mock(FileObject.class);
        when(fsFilesManager.resolveSibling(processableFile, FSSendMessagesService.METADATA_FILE_NAME)).thenReturn(metadataFile);
        when(metadataFile.exists()).thenReturn(false);
        when(processableFile.getName()).thenReturn(mock(FileName.class));
        when(processableFile.getName().getURI()).thenReturn("nonexistent_file");

        fsProcessFileService.processFile(processableFile, domain);

        verify(backendFSPlugin, never()).submit(any(FSMessage.class));
    }
}
