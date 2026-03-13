package eu.domibus.core.payload;

import org.apache.http.client.methods.CloseableHttpResponse;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Wrapper stream that closes the associated HTTP response when the stream is closed.
 */
public class AutoCloseableHttpInputStream extends FilterInputStream {

    private final CloseableHttpResponse response;

    public AutoCloseableHttpInputStream(InputStream in, CloseableHttpResponse response) {
        super(in);
        this.response = response;
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            if (response != null) {
                try {
                    response.close();
                } catch (Exception e) {
                    // ignore
                }
            }
        }
    }
}
