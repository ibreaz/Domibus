package eu.domibus.plugin.fs.queue;

import eu.domibus.ext.services.DomibusConfigurationExtService;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.plugin.fs.FSFilesManager;
import eu.domibus.plugin.fs.FSTestHelper;
import eu.domibus.plugin.fs.worker.FSAuthenticationService;
import eu.domibus.plugin.fs.worker.FSSendMessagesService;
import org.apache.commons.io.IOUtils;
import org.apache.commons.vfs2.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import jakarta.jms.Message;
import java.io.IOException;
import java.io.InputStream;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
public class FSSendMessageListenerTest {

    @InjectMocks
    FSSendMessageListener fsSendMessageListener;

    @Mock
    private FSSendMessagesService fsSendMessagesService;

    @Mock
    private FSAuthenticationService fsAuthenticationService;


    @Mock
    private DomibusConfigurationExtService domibusConfigurationExtService;

    @Mock
    FSFilesManager fsFilesManager;

    private FileObject rootDir;
    private FileObject outgoingFolder;
    private FileObject contentFile;

    @BeforeEach
    public void setUp() throws IOException {
        String location = "ram:///FSSendMessageListenerTest";

        FileSystemManager fsManager = VFS.getManager();
        rootDir = fsManager.resolveFile(location);
        rootDir.createFolder();

        outgoingFolder = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER);
        outgoingFolder.createFolder();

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
    public void test_onMessage_FileExists_Success(final @Mock Message message, final @Mock FileObject file) throws Exception {
        final String domain = null;
        final String fileName = "ram:" + contentFile.getURL().getFile();
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domain);
        when(message.getStringProperty(MessageConstants.FILE_NAME)).thenReturn(fileName);

        //tested method
        fsSendMessageListener.onMessage(message);

        org.mockito.ArgumentCaptor<String> domainActualCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
verify(fsAuthenticationService).authenticateForDomain(domain);
verify(fsSendMessagesService).processFileSafely(any(FileObject.class), domainActualCaptor.capture());
Assertions.assertEquals(domain, domainActualCaptor.getValue());
        verifyNoMoreInteractions(fsAuthenticationService, fsSendMessagesService);
    }

    @Test
    public void test_onMessage_FileDoesntExist_Error(final @Mock Message message, final @Mock FileObject file) throws Exception {
        final String domain = null;
        final String fileName = "ram:" + contentFile.getURL().getFile() + "bla";
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domain);
        when(message.getStringProperty(MessageConstants.FILE_NAME)).thenReturn(fileName);

        //tested method
        fsSendMessageListener.onMessage(message);
        verify(fsSendMessagesService, atMost(0)).processFileSafely(any(FileObject.class), anyString());
    }

    @Test
    public void test_onMessage_BlankFilename_Error(final @Mock Message message, final @Mock FileObject file) throws Exception {
        final String domain = null;
        final String fileName = "";
        when(message.getStringProperty(MessageConstants.DOMAIN)).thenReturn(domain);
        when(message.getStringProperty(MessageConstants.FILE_NAME)).thenReturn(fileName);

        //tested method
        fsSendMessageListener.onMessage(message);
        verify(fsSendMessagesService, atMost(0)).processFileSafely(any(FileObject.class), anyString());
    }
}
