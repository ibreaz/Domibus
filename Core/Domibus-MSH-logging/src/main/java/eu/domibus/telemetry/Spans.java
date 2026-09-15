package eu.domibus.telemetry;

import eu.domibus.logging.DomibusLogger;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;

/**
 * Helper for wrapping a block of code in a child span. The span is nested under the
 * span currently active on the thread, the exceptions are propagated 
 * and the span is marked ERROR when the body throws.
 *
 * Inside the body, {@code Span.current()} returns the span created here, so additional
 * attributes can be attached to it.
 */
public final class Spans {

    public static final String INSTRUMENTATION_SCOPE = "eu.domibus";

    private Spans() {
    }

    public static void setIfNotBlank(Span span, String key, String value) {
        if (StringUtils.isNotBlank(value)) {
            span.setAttribute(key, value);
        }
    }

    public static void stampContext(Span span) {
        setIfNotBlank(span, SpanAttributes.MESSAGE_ID, getMDC(DomibusLogger.MDC_MESSAGE_ID));
        setIfNotBlank(span, SpanAttributes.DOMAIN_CODE, getMDC(DomibusLogger.MDC_DOMAIN));
        stampParties(span, getMDC(DomibusLogger.MDC_FROM), getMDC(DomibusLogger.MDC_TO));
    }

    /**
     * Records the sending and receiving party ids of the user message on the span.
     */
    public static void stampParties(Span span, String fromParty, String toParty) {
        setIfNotBlank(span, SpanAttributes.MESSAGE_FROM, fromParty);
        setIfNotBlank(span, SpanAttributes.MESSAGE_TO, toParty);
    }

    private static String getMDC(String key) {
        return MDC.get(DomibusLogger.MDC_PROPERTY_PREFIX + key);
    }

    public static void stampCorrelationId(Span span, String correlationId) {
        setIfNotBlank(span, SpanAttributes.CORRELATION_ID, correlationId);
    }

    @FunctionalInterface
    public interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }

    public static <T> T inSpan(String name, SpanKind kind, ThrowingSupplier<T> body) {
        Tracer tracer = GlobalOpenTelemetry.get().getTracer(INSTRUMENTATION_SCOPE);
        Span span = tracer.spanBuilder(name).setSpanKind(kind).startSpan();
        try (Scope scope = span.makeCurrent()) {
            return body.get();
        } catch (Throwable t) {
            span.recordException(t);
            span.setStatus(StatusCode.ERROR, t.getMessage());
            return sneakyThrow(t);
        } finally {
            stampContext(span);
            span.end();
        }
    }

    public static void runInSpan(String name, SpanKind kind, ThrowingRunnable body) {
        inSpan(name, kind, () -> {
            body.run();
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T, E extends Throwable> T sneakyThrow(Throwable e) throws E {
        throw (E) e;
    }
}
