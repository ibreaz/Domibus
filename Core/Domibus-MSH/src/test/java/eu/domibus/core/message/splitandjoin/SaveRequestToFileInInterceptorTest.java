package eu.domibus.core.message.splitandjoin;

import eu.domibus.api.exceptions.DomibusCoreErrorCode;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.core.ebms3.sender.client.MSHDispatcher;
import org.apache.cxf.binding.soap.SoapMessage;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.ExchangeImpl;
import org.apache.cxf.message.Message;
import org.apache.cxf.message.MessageImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * @since 6.0
 */
@ExtendWith(MockitoExtension.class)
class SaveRequestToFileInInterceptorTest {

    private static final String MESSAGE_ID = "messageId";
    private static final String DOMAIN_CODE = "default";
    private static final String CONTENT = "source message content";

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    SplitAndJoinService splitAndJoinService;

    @TempDir
    Path tempDir;

    SaveRequestToFileInInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new SaveRequestToFileInInterceptor();
        interceptor.setDomainContextProvider(domainContextProvider);
        interceptor.setSplitAndJoinService(splitAndJoinService);
    }

    @Test
    void handleMessage_storesTheSourceMessageInTheResolvedTemporaryDirectory() throws IOException {
        // EDELIVERY-17641: the location comes from the service, which resolves a relative value and creates the directory
        Path temporaryDirectory = Files.createDirectories(tempDir.resolve("blue").resolve("split"));
        String fileName = temporaryDirectory.resolve("sourceFile").toString();
        when(splitAndJoinService.getTemporaryDirectoryLocation()).thenReturn(temporaryDirectory.toString());
        when(splitAndJoinService.generateSourceFileName(temporaryDirectory.toString())).thenReturn(fileName);
        SoapMessage message = createMessage();

        interceptor.handleMessage(message);

        verify(domainContextProvider).setCurrentDomainWithValidation(DOMAIN_CODE);
        assertEquals(CONTENT, Files.readString(Path.of(fileName), StandardCharsets.UTF_8));
        assertEquals(fileName, message.getExchange().get(MSHSourceMessageWebservice.SOURCE_MESSAGE_FILE));
    }

    @Test
    void handleMessage_temporaryDirectoryNotAvailable() throws IOException {
        when(splitAndJoinService.getTemporaryDirectoryLocation())
                .thenThrow(new SplitAndJoinException(DomibusCoreErrorCode.DOM_001, "The property [domibus.attachment.temp.storage.location] is not defined"));
        SoapMessage message = createMessage();

        Fault fault = assertThrows(Fault.class, () -> interceptor.handleMessage(message));

        assertInstanceOf(SplitAndJoinException.class, fault.getCause());
        verify(splitAndJoinService, never()).generateSourceFileName(anyString());
        try (Stream<Path> files = Files.list(tempDir)) {
            assertEquals(0, files.count());
        }
    }

    private SoapMessage createMessage() {
        SoapMessage message = new SoapMessage(new MessageImpl());
        message.setExchange(new ExchangeImpl());
        Map<String, List<String>> headers = new HashMap<>();
        headers.put(MSHDispatcher.HEADER_DOMIBUS_MESSAGE_ID, List.of(MESSAGE_ID));
        headers.put(MSHDispatcher.HEADER_DOMIBUS_SPLITTING_COMPRESSION, List.of("false"));
        headers.put(DomainContextProvider.HEADER_DOMIBUS_DOMAIN, List.of(DOMAIN_CODE));
        message.put(Message.PROTOCOL_HEADERS, headers);
        message.put(Message.CONTENT_TYPE, "multipart/related; type=\"application/soap+xml\"; boundary=\"uuid:boundary\"");
        InputStream content = new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8));
        message.setContent(InputStream.class, content);
        return message;
    }
}
