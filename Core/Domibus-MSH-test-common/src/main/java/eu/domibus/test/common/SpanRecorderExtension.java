package eu.domibus.test.common;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * JUnit extension that installs an in-memory OpenTelemetry SDK for each test and keeps the spans ended during the test,
 * so a test can check which spans the code under test created.
 */
public class SpanRecorderExtension implements BeforeEachCallback, AfterEachCallback {

    private final List<SpanData> endedSpans = new CopyOnWriteArrayList<>();

    private OpenTelemetrySdk openTelemetrySdk;

    @Override
    public void beforeEach(ExtensionContext context) {
        endedSpans.clear();
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(new RecordingSpanProcessor())
                .build();
        openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .build();
        GlobalOpenTelemetry.resetForTest();
        GlobalOpenTelemetry.set(openTelemetrySdk);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        GlobalOpenTelemetry.resetForTest();
        openTelemetrySdk.close();
    }

    /**
     * Returns the names of the spans ended so far, in the order they ended.
     */
    public List<String> getSpanNames() {
        return endedSpans.stream()
                .map(SpanData::getName)
                .toList();
    }

    /**
     * Returns the first ended span with the given name, or null when there is none.
     */
    public SpanData findSpan(String name) {
        return endedSpans.stream()
                .filter(span -> name.equals(span.getName()))
                .findFirst()
                .orElse(null);
    }

    private class RecordingSpanProcessor implements SpanProcessor {

        @Override
        public void onStart(Context parentContext, ReadWriteSpan span) {
        }

        @Override
        public boolean isStartRequired() {
            return false;
        }

        @Override
        public void onEnd(ReadableSpan span) {
            endedSpans.add(span.toSpanData());
        }

        @Override
        public boolean isEndRequired() {
            return true;
        }
    }
}
