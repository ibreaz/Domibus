package eu.domibus.api.datasource;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static java.nio.charset.StandardCharsets.UTF_8;

class AutoCloseDataSourceTest {

    private static final String NAME = "fragment.mime_1";
    private static final String CONTENT_TYPE = "application/octet-stream";
    private static final byte[] CONTENT = "fragment content".getBytes(UTF_8);

    @Test
    void lazyConstructor_doesNotOpenStreamUntilRead() {
        AtomicInteger openCount = new AtomicInteger();

        new AutoCloseDataSource(NAME, CONTENT_TYPE, countingSupplier(openCount));

        Assertions.assertEquals(0, openCount.get());
    }

    @Test
    void lazyConstructor_opensStreamOnGetInputStream() throws IOException {
        AtomicInteger openCount = new AtomicInteger();
        AutoCloseDataSource dataSource = new AutoCloseDataSource(NAME, CONTENT_TYPE, countingSupplier(openCount));

        try (InputStream inputStream = dataSource.getInputStream()) {
            Assertions.assertEquals(1, openCount.get());
            Assertions.assertArrayEquals(CONTENT, inputStream.readAllBytes());
        }
    }

    @Test
    void lazyConstructor_opensNewStreamOnEachGetInputStream() throws IOException {
        AtomicInteger openCount = new AtomicInteger();
        AutoCloseDataSource dataSource = new AutoCloseDataSource(NAME, CONTENT_TYPE, countingSupplier(openCount));

        try (InputStream first = dataSource.getInputStream()) {
            Assertions.assertArrayEquals(CONTENT, first.readAllBytes());
        }
        try (InputStream second = dataSource.getInputStream()) {
            Assertions.assertArrayEquals(CONTENT, second.readAllBytes());
        }

        Assertions.assertEquals(2, openCount.get());
    }

    @Test
    void getInputStream_closesUnderlyingStreamWhenFullyRead() throws IOException {
        CloseTrackingInputStream underlying = new CloseTrackingInputStream(CONTENT);
        AutoCloseDataSource dataSource = new AutoCloseDataSource(NAME, CONTENT_TYPE, () -> underlying);

        InputStream inputStream = dataSource.getInputStream();
        Assertions.assertFalse(underlying.closed);

        inputStream.readAllBytes();

        Assertions.assertTrue(underlying.closed);
    }

    @Test
    void streamConstructor_returnsGivenStream() throws IOException {
        AutoCloseDataSource dataSource = new AutoCloseDataSource(NAME, CONTENT_TYPE, new ByteArrayInputStream(CONTENT));

        try (InputStream inputStream = dataSource.getInputStream()) {
            Assertions.assertArrayEquals(CONTENT, inputStream.readAllBytes());
        }
    }

    @Test
    void metadataAndOutputStream() {
        AutoCloseDataSource dataSource = new AutoCloseDataSource(NAME, CONTENT_TYPE, () -> new ByteArrayInputStream(CONTENT));

        Assertions.assertEquals(NAME, dataSource.getName());
        Assertions.assertEquals(CONTENT_TYPE, dataSource.getContentType());
        Assertions.assertThrows(UnsupportedOperationException.class, dataSource::getOutputStream);
    }

    private static Supplier<InputStream> countingSupplier(AtomicInteger openCount) {
        return () -> {
            openCount.incrementAndGet();
            return new ByteArrayInputStream(CONTENT);
        };
    }

    private static class CloseTrackingInputStream extends ByteArrayInputStream {
        private boolean closed;

        CloseTrackingInputStream(byte[] content) {
            super(content);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
