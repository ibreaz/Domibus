package eu.domibus.telemetry;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.apache.commons.lang3.StringUtils;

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
