package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;

import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class MetricsAspectTest {

    @Mock
    protected MetricRegistry metricRegistry;

    @InjectMocks
    private MetricsAspect metricsAspect;


    @Test
    public void surroundWithATimer(@Mock ProceedingJoinPoint pjp, @Mock Timer timer, @Mock com.codahale.metrics.Timer.Context methodTimer) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        metricsAspect.surroundWithATimer(pjp, timer);
        verify(pjp).proceed();
        verify(methodTimer).stop();
    }

    @Test
    public void surroundWithATimerInPlugin(@Mock ProceedingJoinPoint pjp, @Mock eu.domibus.ext.domain.metrics.Timer timer, @Mock com.codahale.metrics.Timer.Context methodTimer) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        metricsAspect.surroundWithATimer(pjp, timer);
        verify(pjp).proceed();
        verify(methodTimer).stop();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void surroundWithACounter(@Mock ProceedingJoinPoint pjp, @Mock Counter timer, @Mock com.codahale.metrics.Counter counter) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
//        com.codahale.metrics.Counter counter = metricRegistry.counter("java.lang.String." + metricName + ".counter");
//        when(timer.value()).thenReturn(metricName);
//        when(timer.clazz()).thenReturn(testClass, counter);
        metricsAspect.surroundWithACounter(pjp, timer);
        verify(counter).inc();
        verify(pjp).proceed();
        verify(counter).dec();
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void surroundWithACounterInPlugin(@Mock ProceedingJoinPoint pjp, @Mock eu.domibus.ext.domain.metrics.Counter timer, @Mock com.codahale.metrics.Counter counter) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
//        com.codahale.metrics.Counter counter = metricRegistry.counter("java.lang.String." + metricName + ".counter");
//        when(timer.value()).thenReturn(metricName);
//        when(timer.clazz()).thenReturn(testClass, counter);
        metricsAspect.surroundWithACounter(pjp, timer);
        verify(counter).inc();
        verify(pjp).proceed();
        verify(counter).dec();
    }




}
