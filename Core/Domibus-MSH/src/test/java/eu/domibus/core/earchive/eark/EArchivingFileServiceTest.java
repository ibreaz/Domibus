package eu.domibus.core.earchive.eark;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.domibus.api.earchive.DomibusEArchiveException;
import eu.domibus.api.earchive.DomibusEArchiveExportException;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.RawEnvelopeDto;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.usermessage.UserMessageService;
import eu.domibus.core.message.nonrepudiation.UserMessageRawEnvelopeDao;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.tika.mime.MimeTypes;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.activation.DataHandler;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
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
    private long entityId;

    @BeforeEach
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);
        entityId = new Random().nextLong();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getArchivingFiles_happyFlow() throws IOException {
        RawEnvelopeDto rawEnvelopeDto = Mockito.mock(RawEnvelopeDto.class);
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        InputStream inputStream = Mockito.mock(InputStream.class);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(rawEnvelopeDto.getRawXmlMessageAsStream()).thenReturn(new ByteArrayInputStream(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getInputStream()).thenReturn(inputStream);
        Mockito.when(partInfo1.getMime()).thenReturn(MimeTypes.XML);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);

        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(entityId);

        assertThat(IOUtils.toString(archivingFiles.get(EArchivingFileService.SOAP_ENVELOPE_XML).getInputStream(), StandardCharsets.UTF_8), is(RAW_ENVELOPE_CONTENT));
        assertThat(archivingFiles.get(MESSAGE + ".attachment.xml").getInputStream(), is(inputStream));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getArchivingFiles_compressedAttachment() throws IOException {
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        InputStream inputStream = Mockito.mock(InputStream.class);
        RawEnvelopeDto rawEnvelopeDto = new RawEnvelopeDto(1L, getCompressedBytes(RAW_ENVELOPE_CONTENT), true);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getInputStream()).thenReturn(inputStream);
        Mockito.when(partInfo1.getMime()).thenReturn(MimeTypes.XML);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);

        Map<String, ArchivingFileDTO> archivingFiles = eArchivingFileService.getArchivingFiles(entityId);

        assertThat(IOUtils.toString(archivingFiles.get(EArchivingFileService.SOAP_ENVELOPE_XML).getInputStream(), StandardCharsets.UTF_8), is(RAW_ENVELOPE_CONTENT));
        assertThat(archivingFiles.get(MESSAGE + ".attachment.xml").getInputStream(), is(inputStream));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getArchivingFiles_partInfoWithoutDataHandler() {
        RawEnvelopeDto rawEnvelopeDto = Mockito.mock(RawEnvelopeDto.class);
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(rawEnvelopeDto.getRawXmlMessageAsStream()).thenReturn(new ByteArrayInputStream(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(null);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfo1.getMime()).thenReturn(MimeTypes.XML);

        Assertions.assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFiles(entityId));
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getArchivingFiles_partInfoIOException() throws IOException {
        RawEnvelopeDto rawEnvelopeDto = Mockito.mock(RawEnvelopeDto.class);
        PartInfo partInfo1 = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        List<PartInfo> partInfos = Collections.singletonList(partInfo1);

        Mockito.when(rawEnvelopeDto.getRawXmlMessageAsStream()).thenReturn(new ByteArrayInputStream(RAW_ENVELOPE_CONTENT.getBytes(StandardCharsets.UTF_8)));
        Mockito.when(userMessageRawEnvelopeDao.findRawXmlByEntityId(entityId)).thenReturn(rawEnvelopeDto);
        Mockito.when(partInfoService.findPartInfo(entityId)).thenReturn(partInfos);
        Mockito.when(partInfo1.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getInputStream()).thenThrow(new IOException());
        Mockito.when(partInfo1.getMime()).thenReturn(MimeTypes.XML);
        Mockito.when(partInfo1.getHref()).thenReturn(CID + MESSAGE);
        Mockito.when(partInfo1.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Mockito.when(partInfo1.getUserMessage().getMessageId()).thenReturn("messageId");

        Assertions.assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFiles(entityId));
    }

    @Test
    public void getFile() throws IOException {
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        byte[] compressedBytes = getCompressedBytes(RAW_ENVELOPE_CONTENT);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getInputStream()).thenReturn(new ByteArrayInputStream(compressedBytes));
        Mockito.when(partInfo.getMime()).thenReturn(MimeTypes.XML);
        Mockito.when(partInfo.getLength()).thenReturn((long) compressedBytes.length);

        ArchivingFileDTO file = eArchivingFileService.getArchivingFileDTO(1L, partInfo);
        assertNotNull(file, "message.attachment.xml");
    }

    @Test
    public void getFile_exception() throws IOException {
        PartInfo partInfo = Mockito.mock(PartInfo.class);
        DataHandler dataHandler = Mockito.mock(DataHandler.class);
        Mockito.when(partInfo.getPayloadDatahandler()).thenReturn(dataHandler);
        Mockito.when(dataHandler.getInputStream()).thenThrow(new IOException("TEST"));
        Mockito.when(partInfo.getUserMessage()).thenReturn(Mockito.mock(UserMessage.class));
        Mockito.when(partInfo.getUserMessage().getMessageId()).thenReturn("partInfoMessageId");
        Mockito.when(partInfo.getHref()).thenReturn("href");

        DomibusEArchiveExportException ex = assertThrows(DomibusEArchiveExportException.class, () -> eArchivingFileService.getArchivingFileDTO(1L, partInfo));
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
