package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.Snapshot;
import com.codahale.metrics.Timer;
import eu.domibus.AbstractIT;
import org.hamcrest.MatcherAssert;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.TimeUnit;

import static com.codahale.metrics.MetricRegistry.name;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class MetricsConfigurationIT extends AbstractIT {
    private Thread threadExecutingMethodToTime;
    @Autowired
    private MetricRegistry metricRegistry;

    @Test
    public void testMetricRegistryWithoutException() {
        Timer timer = metricRegistry.timer(name("timer"));
        Snapshot snapshotOne = timer.getSnapshot();

        try {
            Timer.Context context = timer.time();
            methodToTime();
            context.stop();
        }catch (Throwable t){

        }

        Snapshot snapshotTwo = timer.getSnapshot();
        MatcherAssert.assertThat("Expected to register time when the method to time doesn't throw any exceptions", snapshotTwo.getValues().length, greaterThan(snapshotOne.getValues().length));
        assertNotEquals(snapshotTwo, snapshotOne);
    }

    @Test
    public void testMetricRegistryWithException() {
        Timer timer = metricRegistry.timer(name("timer"));
        long countOne = timer.getCount();

        try {
            Timer.Context context = timer.time();
            methodToTimeThrowingException();
            context.stop();
        }catch (Throwable t){

        }

        long countTwo = timer.getCount();
        MatcherAssert.assertThat("Expected to not register time if the method to time throws an exception", countTwo, equalTo(countOne));
    }

    @Test
    public void testMetricRegistryRunnableWithException() {
        Timer timer = metricRegistry.timer(name("timer"));
        long countOne = timer.getCount();
        Thread currentThread = Thread.currentThread();

        try {
            Runnable runnable = this::methodToTimeThrowingException;
            timer.time(runnable);
        }catch (Throwable t){

        }

        long countTwo = timer.getCount();
        MatcherAssert.assertThat("Expected to register time even if the method to time throws an exception", countTwo, greaterThan(countOne));
        assertEquals("The method to time should not be executed in a new thread", currentThread, threadExecutingMethodToTime);
    }

    private void methodToTimeThrowingException() {
        threadExecutingMethodToTime = Thread.currentThread();
        throw new RuntimeException();
    }

    private void methodToTime() {
        try {
            TimeUnit.SECONDS.sleep(1);
        } catch (InterruptedException e) {
        }
    }
}