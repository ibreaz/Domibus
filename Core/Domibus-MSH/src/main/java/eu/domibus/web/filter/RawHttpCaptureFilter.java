package eu.domibus.web.filter;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;

import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.Enumeration;

/**
 * Servlet filter that saves all incoming HTTP messages (raw bytes, including attachments) to disk
 * before they reach CXF inbound interceptors. Saves content exactly as received without any transformation.
 */
public class RawHttpCaptureFilter implements Filter {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(RawHttpCaptureFilter.class);

    private static final String DEFAULT_DIR = System.getProperty("java.io.tmpdir") + File.separator + "domibus-http-incoming";
    private static final ThreadLocal<SimpleDateFormat> TS_FORMAT = ThreadLocal.withInitial(() -> {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT);
        sdf.setTimeZone(TimeZone.getDefault());
        return sdf;
    });

    private Path baseDir;

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        String dir = filterConfig != null ? filterConfig.getInitParameter("captureDir") : null;
        if (dir == null || dir.trim().isEmpty()) {
            dir = DEFAULT_DIR;
        }
        baseDir = Paths.get(dir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(baseDir);
        } catch (IOException e) {
            LOG.warn("Could not create capture directory [{}]", baseDir, e);
        }
        LOG.info("Raw HTTP capture enabled. Directory: [{}]", baseDir);
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest)) {
            chain.doFilter(request, response);
            return;
        }

        HttpServletRequest httpReq = (HttpServletRequest) request;

        // Wrap to read raw body and allow downstream to read again
        RawBodyRequestWrapper wrapper = new RawBodyRequestWrapper(httpReq);
        byte[] body = wrapper.getCachedBody();

        // Save headers and raw bytes to disk (including 0-length bodies)
        try {
            String fileName = buildFileName(httpReq);
            Path outPath = baseDir.resolve(fileName);
            // Write headers companion file first
            Path headersPath = buildHeadersPathFrom(outPath);
            writeHeadersFile(httpReq, headersPath);

            // Write body as-is
            try (FileOutputStream fos = new FileOutputStream(outPath.toFile())) {
                fos.write(body);
            }
            LOG.debug("Saved incoming HTTP request to [{}] ({} bytes), headers: [{}]", outPath, body.length, headersPath);
        } catch (Exception ex) {
            // Do not break the flow on capture issues
            LOG.warn("Failed to save incoming HTTP request", ex);
        }

        chain.doFilter(wrapper, response);
    }

    protected String buildFileName(HttpServletRequest req) {
        String ts = TS_FORMAT.get().format(new Date());
        String rnd = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return ts + "_" + rnd + ".bin";
    }

    protected Path buildHeadersPathFrom(Path bodyPath) {
        String fn = bodyPath.getFileName().toString();
        String headersFn = fn.endsWith(".bin") ? fn.substring(0, fn.length() - 4) + ".headers" : fn + ".headers";
        return bodyPath.getParent() != null ? bodyPath.getParent().resolve(headersFn) : Paths.get(headersFn);
    }

    protected void writeHeadersFile(HttpServletRequest req, Path headersPath) {
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(headersPath.toFile()), StandardCharsets.UTF_8))) {
            // Start line
            String uri = req.getRequestURI();
            String qs = req.getQueryString();
            if (qs != null && !qs.isEmpty()) {
                uri = uri + "?" + qs;
            }
            writer.write(req.getMethod() + " " + uri + " " + req.getProtocol());
            writer.write("\r\n");

            // Headers
            Enumeration<String> headerNames = req.getHeaderNames();
            if (headerNames != null) {
                while (headerNames.hasMoreElements()) {
                    String name = headerNames.nextElement();
                    Enumeration<String> values = req.getHeaders(name);
                    if (values == null || !values.hasMoreElements()) {
                        writer.write(name + ":\r\n");
                        continue;
                    }
                    while (values.hasMoreElements()) {
                        String value = values.nextElement();
                        writer.write(name + ": " + value);
                        writer.write("\r\n");
                    }
                }
            }

            // End with an empty line like HTTP would before body (for readability)
            writer.write("\r\n");
        } catch (Exception e) {
            LOG.warn("Could not write headers file for incoming HTTP request at [{}]", headersPath, e);
        }
    }

    @Override
    public void destroy() {
    }
}
