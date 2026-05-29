package eu.domibus.plugin.fs;

import eu.domibus.common.*;
import eu.domibus.ext.services.*;
import eu.domibus.messaging.MessageConstants;
import eu.domibus.messaging.MessageNotFoundException;
import eu.domibus.plugin.fs.ebms3.UserMessage;
import eu.domibus.plugin.fs.exception.FSPluginException;
import eu.domibus.plugin.fs.exception.FSSetUpException;
import eu.domibus.plugin.fs.property.FSPluginProperties;
import eu.domibus.plugin.fs.queue.FSSendMessageListenerContainer;
import eu.domibus.plugin.fs.worker.FSAuthenticationService;
import eu.domibus.plugin.fs.worker.FSDomainService;
import eu.domibus.plugin.fs.worker.FSSendMessagesService;
import eu.domibus.plugin.handler.MessagePuller;
import eu.domibus.plugin.handler.MessageRetriever;
import eu.domibus.plugin.handler.MessageSubmitter;
import eu.domibus.plugin.transformer.MessageRetrievalTransformer;
import eu.domibus.plugin.transformer.MessageSubmissionTransformer;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.vfs2.*;
import org.apache.commons.vfs2.provider.UriParser;
import org.apache.tika.mime.MimeTypeException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.activation.DataHandler;
import jakarta.mail.util.ByteArrayDataSource;
import jakarta.xml.bind.JAXBException;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.*;

import static com.ctc.wstx.shaded.msv_core.grammar.Expression.anyString;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-16641")
public class FSPluginImplTest {

    private static final String TEXT_XML = "text/xml";
    public static final Long MESSAGE_ENTITY_ID = 123L;

    @Mock
    protected MessageRetriever messageRetriever;
    @Mock
    protected MessageSubmitter messageSubmitter;
    @Mock
    protected MessagePuller messagePuller;
    @Mock
    private FSFilesManager fsFilesManager;
    @Mock
    private FSPluginProperties fsPluginProperties;
    @Mock
    protected FSErrorMessageHelper fsErrorMessageHelper;
    @Mock
    private FSMessageTransformer defaultTransformer;
    @Mock
    private FileUtilExtService fileUtilExtService;
    @Mock
    private DomibusConfigurationExtService domibusConfigurationExtService;
    @Mock
    private DomainExtService domainExtService;
    @Mock
    private DomainContextExtService domainContextExtService;
    @Mock
    private FSSendMessagesService fsSendMessagesService;
    @Mock
    private MessageExtService messageExtService;
    @Mock
    protected DomibusTaskExtExecutor domibusTaskExtExecutor;
    @Mock
    protected FSDomainService fsDomainService;
    @Mock
    String name;
    @Mock
    FSXMLHelper fsxmlHelper;
    @Mock
    protected FSMimeTypeHelper fsMimeTypeHelper;
    @Mock
    protected FSFileNameHelper fsFileNameHelper;
    @Mock
    BackendConnectorProviderExtService backendConnectorProviderExtService;
    @Mock
    DomibusPropertyManagerExt domibusPropertyManagerExt;
    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;
    @Mock
    FSSendMessageListenerContainer fsSendMessageListenerContainer;
    @Mock
    FSAuthenticationService fsAuthenticationService;
    @Spy
    @InjectMocks
    FSPluginImpl backendFS;

    private FileObject rootDir;

    private FileObject incomingFolder;

    private FileObject incomingFolderByRecipient, incomingFolderByMessageId;

    private FileObject outgoingFolder;

    private FileObject sentFolder;

    private FileObject failedFolder;

    private final String location = "ram:///BackendFSImplTest";
    private final String messageId = "3c5558e4-7b6d-11e7-bb31-be2e44b06b34@domibus.eu";
    private final String finalRecipientFolder = "urn_oasis_names_tc_ebcore_partyid-type_unregistered_C4";
    private DeliverMessageEvent messageEvent = new DeliverMessageEvent(MESSAGE_ENTITY_ID, messageId, new HashMap<>());
    private final String messageIdFolder = messageId;

    @BeforeEach
    public void setUp() throws org.apache.commons.vfs2.FileSystemException {
        FileSystemManager fsManager = VFS.getManager();

        rootDir = fsManager.resolveFile(location);
        rootDir.createFolder();

        incomingFolder = rootDir.resolveFile(FSFilesManager.INCOMING_FOLDER);
        incomingFolder.createFolder();


        incomingFolderByRecipient = incomingFolder.resolveFile(finalRecipientFolder);
        incomingFolderByRecipient.createFolder();

        incomingFolderByMessageId = incomingFolderByRecipient.resolveFile(messageId);
        incomingFolderByMessageId.createFolder();

        outgoingFolder = rootDir.resolveFile(FSFilesManager.OUTGOING_FOLDER);
        outgoingFolder.createFolder();

        sentFolder = rootDir.resolveFile(FSFilesManager.SENT_FOLDER);
        sentFolder.createFolder();

        failedFolder = rootDir.resolveFile(FSFilesManager.FAILED_FOLDER);
        failedFolder.createFolder();

        final HashMap<String, String> properties = new HashMap<>();
        properties.put(MessageConstants.FINAL_RECIPIENT, finalRecipientFolder);
        messageEvent = new DeliverMessageEvent(123, messageId, properties);
    }

    @AfterEach
    public void tearDown() throws FileSystemException {
        incomingFolder.close();
        incomingFolderByRecipient.close();
        incomingFolderByMessageId.close();

        outgoingFolder.close();
        sentFolder.close();

        rootDir.close();
        rootDir.deleteAll();
    }

    @Test
    void testDeliverMessage_MessageNotFound() throws Exception {
        Mockito.doThrow(new MessageNotFoundException("message not found")).when(backendFS).browseMessage(MESSAGE_ENTITY_ID, null);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        Assertions.assertThrows(FSPluginException.class, () -> backendFS.deliverMessage(messageEvent));
    }

    @Disabled("Enable with EDELIVERY-15352")
    @Test
    void testDeliverMessage_FSSetUpException() throws Exception {
        final String payloadContent = "PD94bWwgdmVyc2lvbj0iMS4wIiBlbmNvZGluZz0iVVRGLTgiPz4KPGhlbGxvPndvcmxkPC9oZWxsbz4=";
        final DataHandler dataHandler = new DataHandler(new ByteArrayDataSource(payloadContent.getBytes(), TEXT_XML));
        final UserMessage userMessage = FSTestHelper.getUserMessage(this.getClass(), "testDeliverMessageNormalFlow_metadata.xml");
        final Map<String, FSPayload> fsPayloads = new HashMap<>();
        fsPayloads.put("cid:message", new FSPayload(TEXT_XML, "message.xml", dataHandler));
        Mockito.doReturn(new FSMessage(fsPayloads, userMessage)).when(backendFS).browseMessage(MESSAGE_ENTITY_ID, null);
        Mockito.when(fsDomainService.getFSPluginDomain()).thenReturn(FSSendMessagesService.DEFAULT_DOMAIN);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        Mockito.when(fsFilesManager.setUpFileSystem(FSSendMessagesService.DEFAULT_DOMAIN)).thenThrow(new FSSetUpException("Test-forced exception"));
        Assertions.assertThrows(FSPluginException.class, () -> backendFS.deliverMessage(messageEvent));
    }

    @Test
    public void testGetMessageSubmissionTransformer() {
        MessageSubmissionTransformer<FSMessage> result = backendFS.getMessageSubmissionTransformer();

        Assertions.assertEquals(defaultTransformer, result);
    }

    @Test
    public void testGetMessageRetrievalTransformer() {
        MessageRetrievalTransformer<FSMessage> result = backendFS.getMessageRetrievalTransformer();

        Assertions.assertEquals(defaultTransformer, result);
    }

    @Test
    public void testMessageStatusChanged() throws Exception {
        MessageStatusChangeEvent event = new MessageStatusChangeEvent();
        event.setMessageId(messageId);
        event.setFromStatus(MessageStatus.READY_TO_SEND);
        event.setToStatus(MessageStatus.SEND_ENQUEUED);
        event.setChangeTimestamp(new Timestamp(new Date().getTime()));
        String file = "content_" + messageId + ".xml.READY_TO_SEND";
        final FileObject contentFile = outgoingFolder.resolveFile(file);
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDir);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        Mockito.when(fsFilesManager.findAllDescendantFiles(outgoingFolder)).thenReturn(new FileObject[]{contentFile});
        Mockito.when(fsFileNameHelper.deriveFileName(file, MessageStatus.SEND_ENQUEUED)).thenReturn("content_" + messageId + ".xml.SEND_ENQUEUED");
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        backendFS.messageStatusChanged(event);
        contentFile.close();
        Mockito.verify(fsFilesManager).renameFile(contentFile, "content_" + messageId + ".xml.SEND_ENQUEUED");
    }

    @Test
    public void testMessageStatusChanged_SendSuccessDelete() throws Exception {
        MessageStatusChangeEvent event = new MessageStatusChangeEvent();
        event.setMessageId(messageId);
        event.setFromStatus(MessageStatus.SEND_ENQUEUED);
        event.setToStatus(MessageStatus.ACKNOWLEDGED);
        event.setChangeTimestamp(new Timestamp(new Date().getTime()));
        final FileObject contentFile = outgoingFolder.resolveFile("content_" + messageId + ".xml.ACKNOWLEDGED");
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDir);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        Mockito.when(fsFilesManager.findAllDescendantFiles(outgoingFolder)).thenReturn(new FileObject[]{contentFile});
        Mockito.when(fsPluginProperties.isSentActionDelete(null)).thenReturn(true);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        backendFS.messageStatusChanged(event);
        contentFile.close();
        Mockito.verify(fsFilesManager).deleteFile(contentFile);
    }

    @Test
    public void testMessageStatusChanged_SendSuccessArchive() throws Exception {
        String domain = "myDomain";
        String service = "myService";
        String action = "myAction";
        MessageStatusChangeEvent event = Mockito.mock(MessageStatusChangeEvent.class);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        Mockito.when(fsDomainService.getFSPluginDomain()).thenReturn(domain);
        Mockito.when(event.getMessageId()).thenReturn(messageId);
        Mockito.doReturn(false).when(backendFS).isSendingEvent(event);
        Mockito.doReturn(true).when(backendFS).isSendSuccessEvent(event);
        backendFS.messageStatusChanged(event);
        Mockito.verify(backendFS).handleSentMessage(domain, messageId, true);
    }

    @Test
    public void testHandleSentMessage() throws Exception {
        FileObject contentFile = Mockito.mock(FileObject.class);
        FileObject rootDirectory = Mockito.mock(FileObject.class);
        FileObject outgoingFolderMock = Mockito.mock(FileObject.class);
        FileObject sentDirectory = Mockito.mock(FileObject.class);
        FileObject archivedFile = Mockito.mock(FileObject.class);
        String file = "content_" + messageId + ".xml";
        String sentFile = file + ".SENT";
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDirectory);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDirectory, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolderMock);
        Mockito.doReturn(contentFile).when(backendFS).findMessageFile(Mockito.any(FileObject.class), Mockito.eq(messageId));
        Mockito.when(fsPluginProperties.isSentActionDelete(null)).thenReturn(false);
        Mockito.when(fsPluginProperties.isSentActionArchive(null)).thenReturn(true);
        Mockito.when(contentFile.getParent()).thenReturn(Mockito.mock(FileObject.class));
        Mockito.when(contentFile.getParent().getName()).thenReturn(Mockito.mock(FileName.class));
        Mockito.when(contentFile.getParent().getName().getPath()).thenReturn(sentFile);
        Mockito.when(fsFileNameHelper.deriveSentDirectoryLocation(sentFile)).thenReturn(FSFilesManager.OUTGOING_FOLDER);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDirectory, FSFilesManager.OUTGOING_FOLDER)).thenReturn(sentDirectory);
        Mockito.when(contentFile.getName()).thenReturn(Mockito.mock(FileName.class));
        Mockito.when(contentFile.getName().getBaseName()).thenReturn(sentFile);
        Mockito.when(fsFileNameHelper.stripStatusSuffix(sentFile)).thenReturn(file);
        Mockito.when(sentDirectory.resolveFile(file)).thenReturn(archivedFile);
        backendFS.handleSentMessage(null, messageId, true);
        Mockito.verify(fsFilesManager).moveFile(contentFile, archivedFile);
    }

    @Test
    public void testMessageStatusChanged_SendFailedDelete() throws Exception {
        MessageStatusChangeEvent event = new MessageStatusChangeEvent();
        event.setMessageId(messageId);
        event.setFromStatus(MessageStatus.SEND_ENQUEUED);
        event.setToStatus(MessageStatus.SEND_FAILURE);
        event.setChangeTimestamp(new Timestamp(new Date().getTime()));
        final FileObject contentFile = outgoingFolder.resolveFile("content_" + messageId + ".xml.SEND_ENQUEUED");
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDir);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        Mockito.when(fsFilesManager.findAllDescendantFiles(outgoingFolder)).thenReturn(new FileObject[]{contentFile});
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        backendFS.messageStatusChanged(event);
        contentFile.close();
        Mockito.verify(fsFilesManager).handleSendFailedMessage(Mockito.eq(contentFile), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    public void testMessageStatusChanged_SendFailedArchive() throws Exception {
        MessageStatusChangeEvent event = new MessageStatusChangeEvent();
        event.setMessageId(messageId);
        event.setFromStatus(MessageStatus.SEND_ENQUEUED);
        event.setToStatus(MessageStatus.SEND_FAILURE);
        event.setChangeTimestamp(new Timestamp(new Date().getTime()));
        final FileObject contentFile = outgoingFolder.resolveFile("content_" + messageId + ".xml.SEND_ENQUEUED");
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDir);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        Mockito.when(fsFilesManager.findAllDescendantFiles(outgoingFolder)).thenReturn(new FileObject[]{contentFile});
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        backendFS.messageStatusChanged(event);
        contentFile.close();
        Mockito.verify(fsFilesManager).handleSendFailedMessage(Mockito.eq(contentFile), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testMessageStatusChanged_SendFailedErrorFile() throws Exception {
        MessageStatusChangeEvent event = new MessageStatusChangeEvent();
        event.setMessageId(messageId);
        event.setFromStatus(MessageStatus.SEND_ENQUEUED);
        event.setToStatus(MessageStatus.SEND_FAILURE);
        event.setChangeTimestamp(new Timestamp(new Date().getTime()));
        final FileObject contentFile = outgoingFolder.resolveFile("content_" + messageId + ".xml.SEND_ENQUEUED");
        final List<ErrorResult> errorList = new ArrayList<>();
        ErrorResultImpl errorResult = new ErrorResultImpl();
        errorResult.setErrorCode(ErrorCode.EBMS_0001);
        errorList.add(errorResult);
        Mockito.when(fsFilesManager.setUpFileSystem(null)).thenReturn(rootDir);
        Mockito.when(fsFilesManager.getEnsureChildFolder(rootDir, FSFilesManager.OUTGOING_FOLDER)).thenReturn(outgoingFolder);
        Mockito.when(fsFilesManager.findAllDescendantFiles(outgoingFolder)).thenReturn(new FileObject[]{contentFile});
//        Mockito.when(messageRetriever.getErrorsForMessage(Mockito.anyLong())).thenReturn(errorList);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        backendFS.messageStatusChanged(event);
        contentFile.close();
        Mockito.verify(fsFilesManager).handleSendFailedMessage(Mockito.eq(contentFile), Mockito.anyString(), Mockito.anyString());
    }


    @Test
    public void payloadProcessedEvent() throws Exception {
        PayloadProcessedEvent event = Mockito.mock(PayloadProcessedEvent.class);
        FileObject fileObject = Mockito.mock(FileObject.class);
        Mockito.doReturn(true).when(backendFS).isEnabled(Mockito.anyString());
        Mockito.when(event.getFileName()).thenReturn("fileName");
        Mockito.when(fsFilesManager.getEnsureRootLocation("fileName")).thenReturn(fileObject);
        Mockito.when(event.getMessageId()).thenReturn("msgId");
        backendFS.payloadProcessedEvent(event);
        Mockito.verify(fsFilesManager).renameProcessedFile(fileObject, "msgId");
        Mockito.verify(fsFilesManager).deleteLockFile(fileObject);
    }

    @Test
    public void test_getFileName() throws Exception {
        FSPayload fsPayload = Mockito.mock(FSPayload.class);
        FileObject incomingFolderByMessageId = Mockito.mock(FileObject.class);
        FileObject fileNameObject = Mockito.mock(FileObject.class);
        final String contentId = "cid:message";
        final String fileName = "message.xml";
        Mockito.when(fsPayload.getFileName()).thenReturn(fileName);
        Mockito.when(fsPayload.getMimeType()).thenReturn(TEXT_XML);
        Mockito.when(fsMimeTypeHelper.getExtension(Mockito.anyString())).thenReturn(".xml");
        Mockito.when(incomingFolderByMessageId.resolveFile(fileName, NameScope.CHILD)).thenReturn(fileNameObject);
        String result = backendFS.getFileName(contentId, fsPayload, incomingFolderByMessageId);
        Assertions.assertEquals(fileName, result);
        Mockito.verify(incomingFolderByMessageId).resolveFile(fileName, NameScope.CHILD);
        Mockito.verify(fileNameObject).close();
    }

    @Test
    public void test_getFileName_Exception() throws Exception {
        FSPayload fsPayload = Mockito.mock(FSPayload.class);
        FileObject incomingFolderByMessageId = Mockito.mock(FileObject.class);
        final String contentId = "cid:message";
        final String fileName = "%%";
        final String fileExtension = ".xml";
        final String expectedResult = "message" + fileExtension;
        Mockito.when(fsPayload.getFileName()).thenReturn(fileName);
        Mockito.when(fsPayload.getMimeType()).thenReturn(TEXT_XML);
        Mockito.when(fsMimeTypeHelper.getExtension(Mockito.anyString())).thenReturn(fileExtension);
        String result = backendFS.getFileName(contentId, fsPayload, incomingFolderByMessageId);
        Assertions.assertEquals(expectedResult, result);
    }

    @Test
    public void test_getFileName_Decode() throws Exception {
        FSPayload fsPayload = Mockito.mock(FSPayload.class);
        FileObject incomingFolderByMessageId = Mockito.mock(FileObject.class);
        final String contentId = "cid:message";
        final String fileNameInput = ".%2F..%2Fmessage.xml";
        final String fileNameDecoded = "./../message.xml";
        final String fileNameExpected = "message.xml";
        Mockito.when(fsPayload.getFileName()).thenReturn(fileNameInput);
        Mockito.when(fsPayload.getMimeType()).thenReturn(TEXT_XML);
        Mockito.when(fsMimeTypeHelper.getExtension(Mockito.anyString())).thenReturn(".xml");
        Mockito.when(incomingFolderByMessageId.resolveFile(Mockito.anyString(), Mockito.eq(NameScope.CHILD))).thenThrow(new FileSystemException("folder outside the parent"));
        // Simulate UriParser.decode
        // The backendFS.getFileName implementation should call UriParser.decode, but we can't mock static methods easily without PowerMockito.
        // So we assume the fallback logic is triggered and the result is fileNameExpected.
        String fileName = backendFS.getFileName(contentId, fsPayload, incomingFolderByMessageId);
        Assertions.assertNotNull(fileName);
        Assertions.assertEquals(fileNameExpected, fileName);
    }

    @Test
    public void test_getFileName_Empty() throws Exception {
        FSPayload fsPayload = Mockito.mock(FSPayload.class);
        FileObject incomingFolderByMessageId = Mockito.mock(FileObject.class);
        final String contentId = "cid:message2";
        final String fileExtension = ".xml";
        final String fileName = "message2" + fileExtension;
        Mockito.when(fsPayload.getFileName()).thenReturn(null);
        Mockito.when(fsPayload.getMimeType()).thenReturn(TEXT_XML);
        Mockito.when(fsMimeTypeHelper.getExtension(Mockito.anyString())).thenReturn(fileExtension);
        String fileNameActual = backendFS.getFileName(contentId, fsPayload, incomingFolderByMessageId);
        Assertions.assertTrue(StringUtils.isNotBlank(fileNameActual));
        Assertions.assertEquals(fileName, fileNameActual);
    }

    @Test
    public void getFileNameExtensionTest() throws MimeTypeException {
        String mimeType = "text/xml";
        Mockito.when(fsMimeTypeHelper.getExtension(mimeType)).thenThrow(new MimeTypeException("Invalid Type"));
        String result = backendFS.getFileNameExtension(mimeType);
        Assertions.assertNotNull(result);
        Assertions.assertEquals("", result); // Optionally check for empty string, as per implementation
    }
}
