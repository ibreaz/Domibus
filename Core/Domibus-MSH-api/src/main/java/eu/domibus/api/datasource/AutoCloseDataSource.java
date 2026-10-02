package eu.domibus.api.datasource;

import org.apache.commons.io.input.AutoCloseInputStream;

import jakarta.activation.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.Supplier;

/**
 * @author Cosmin Baciu
 * @since 5.2
 */
public class AutoCloseDataSource implements DataSource {

    protected String name;
    protected String contentType;
    protected Supplier<InputStream> inputStreamSupplier;

    public AutoCloseDataSource(String name, String contentType, InputStream inputStream) {
        this(name, contentType, () -> inputStream);
    }

    /**
     * The stream is opened lazily, only when {@link #getInputStream()} is called, so that no file handle is held
     * if the data source is never read.
     */
    public AutoCloseDataSource(String name, String contentType, Supplier<InputStream> inputStreamSupplier) {
        this.name = name;
        this.contentType = contentType;
        this.inputStreamSupplier = inputStreamSupplier;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new AutoCloseInputStream(inputStreamSupplier.get());
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        throw new UnsupportedOperationException("AutoCloseDataSource does not support getOutputStream method");
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public String getName() {
        return name;
    }
}
