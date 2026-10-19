package eu.domibus.core.earchive.eark;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.earchive.DomibusEArchiveExportException;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.RawEnvelopeDto;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.DomibusPayloadException;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.api.util.FileServiceUtil;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.tika.mime.MimeTypes;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import jakarta.activation.DataHandler;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author François Gautier
 * @since 5.0
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"ResultOfMethodCallIgnored", "TestMethodWithIncorrectSignature"})
public class EArchivingFileServiceTest {

    public static final String RAW_ENVELOPE_CONTENT = "rawEnvelopeDto";

    public static final String CID = "cid:";

    public static final String MESSAGE = "message";

    @InjectMocks
    private EArchivingFileService eArchivingFileService;

    @Mock
    private UserMessageService userMessageService;

    @Mock
    private PartInfoService partInfoService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private UserMessageRawEnvelopeDao userMessageRawEnvelopeDao;

    @Mock
    private FileServiceUtil fileServiceUtil;
    private long entityId;

    @BeforeEach
    public void setUp() {
        // @Mock/@InjectMocks are already initialized by @ExtendWith(MockitoExtension.class); calling
        // MockitoAnnotations.openMocks(this) here re-creates a second set of mocks that eArchivingFileService
        // (injected once, by the extension) never gets wired to, silently leaving it on unstubbed mocks.
        entityId = new Random().nextLong();
    }

    @Test
    public void getArchivingFiles_compressedAttachment() throws IOException {
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        InputStream inputStream = Mockito.mock(InputStream.class);
        RawEnvelopeDto rawEnvelopeDto = new RawEnvelopeDto(1L, getCompressedBytes(RAW_ENVELOPE_CONTENT), true);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(partInfoService.getClearMimeType(partInfo1)).thenReturn(MimeTypes.XML);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo1)).thenReturn(inputStream);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(fileServiceUtil.urlEncode(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(entityId);

        assertThat(IOUtils.toString(archivingFiles.get(EArchivingFileService.SOAP_ENVELOPE_XML).getInputStream(), StandardCharsets.UTF_8), is(RAW_ENVELOPE_CONTENT));
        assertThat(archivingFiles.get(MESSAGE + ".attachment.xml").getInputStream(), is(inputStream));
    }

    @Test
    public void getArchivingFiles_partInfoWithoutDataHandler() {
        RawEnvelopeDto rawEnvelopeDto = Mockito.mock(RawEnvelopeDto.class);
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(rawEnvelopeDto.getRawXmlMessageAsStream()).thenReturn(new ByteArrayInputStream(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(rawEnvelopeDto.getRawMessage()).thenReturn(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8));
        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(null);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfoService.getClearMimeType(partInfo1)).thenReturn(MimeTypes.XML);
        Mockito.when(partInfo1.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Mockito.when(partInfo1.getUserMessage().getMessageId()).thenReturn("messageId");
        Mockito.when(fileServiceUtil.urlEncode(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        Assertions.assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFiles(entityId));
    }

    @Test
    public void getArchivingFiles_partInfoIOException() {
        RawEnvelopeDto rawEnvelopeDto = Mockito.mock(RawEnvelopeDto.class);
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(rawEnvelopeDto.getRawXmlMessageAsStream()).thenReturn(new ByteArrayInputStream(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(rawEnvelopeDto.getRawMessage()).thenReturn(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8));
        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(partInfoService.getClearMimeType(partInfo1)).thenReturn(MimeTypes.XML);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo1)).thenThrow(new DomibusPayloadException("read failure", new IOException()));
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfo1.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Mockito.when(partInfo1.getUserMessage().getMessageId()).thenReturn("messageId");
        Mockito.when(fileServiceUtil.urlEncode(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        Assertions.assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFiles(entityId));
    }

    @Test
    void getArchivingFiles_exportsClearContentWithClearMimeType_whenPayloadIsAvailable() {
        // given
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        InputStream clearInputStream = new ByteArrayInputStream("<payload/>".getBytes(StandardCharsets.UTF_8));
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(Collections.singletonList(partInfo));
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(Mockito.mock(DataHandler.class));
        Mockito.when(partInfo.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfo.getLength()).thenReturn(10L);
        Mockito.when(partInfoService.getClearMimeType(partInfo)).thenReturn("text/xml");
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenReturn(clearInputStream);
        Mockito.when(fileServiceUtil.urlEncode(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(entityId);

        // then
        ArchivingFileDTO file = archivingFiles.get(MESSAGE + ".attachment.xml");
        assertNotNull(file, "exported file names: " + archivingFiles.keySet());
        assertEquals("text/xml", file.getMimeType());
        assertEquals(10L, file.getSize());
        assertThat(file.getInputStream(), is(clearInputStream));
    }

    @Test
    void getArchivingFiles_exportsBinFile_whenClearMimeTypeIsOctetStream() {
        // given
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(Collections.singletonList(partInfo));
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(Mockito.mock(DataHandler.class));
        Mockito.when(partInfo.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfoService.getClearMimeType(partInfo)).thenReturn("application/octet-stream");
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenReturn(new ByteArrayInputStream(new byte[0]));
        Mockito.when(fileServiceUtil.urlEncode(Mockito.anyString())).thenAnswer(invocation -> invocation.getArgument(0));

        // when
        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(entityId);

        // then
        ArchivingFileDTO file = archivingFiles.get(MESSAGE + ".attachment.bin");
        assertNotNull(file, "exported file names: " + archivingFiles.keySet());
        assertEquals("application/octet-stream", file.getMimeType());
    }

    @Test
    public void getFile() throws IOException {
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        byte[] compressedBytes = getCompressedBytes(RAW_ENVELOPE_CONTENT);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenReturn(new ByteArrayInputStream(compressedBytes));
        Mockito.when(partInfo.getLength()).thenReturn((long) compressedBytes.length);

        ArchivingFileDTO file = eArchivingFileService.getArchivingFileDTO(1L, partInfo, MimeTypes.XML);
        assertNotNull(file, "message.attachment.xml");
    }

    @Test
    public void getFile_exception() {
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(partInfoService.getClearPayloadInputStream(partInfo)).thenThrow(new DomibusPayloadException("TEST", new IOException("TEST")));
        Mockito.when(partInfo.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Mockito.when(partInfo.getUserMessage().getMessageId()).thenReturn("partInfoMessageId");
        Mockito.when(partInfo.getHref()).thenReturn("href");

        DomibusEArchiveExportException ex = assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFileDTO(1L, partInfo, MimeTypes.XML));
        assertTrue(StringUtils.contains(ex.getMessage(), "partInfoMessageId"));
    }

    private byte[] getCompressedBytes(String rawEnvelopeContent) throws IOException {
        byte[] compressedBytes;

        // Compress it
        try (ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()) {
            try (OutputStream gzipOutputStream = new GZIPOutputStream(byteArrayOutputStream)) {
                gzipOutputStream.write(rawEnvelopeContent.getBytes(StandardCharsets.UTF_8));
            }
            compressedBytes = byteArrayOutputStream.toByteArray();
        }
        return compressedBytes;
    }
}
