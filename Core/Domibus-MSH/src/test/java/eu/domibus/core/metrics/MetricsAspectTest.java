package eu.domibus.core.metrics;

import com.codahale.metrics.MetricRegistry;

import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mockito;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class MetricsAspectTest {

    @Mock
    protected MetricRegistry metricRegistry;

    @Mock
    protected com.codahale.metrics.Timer codahaleTimer;

    @InjectMocks
    private MetricsAspect metricsAspect;


    @Test
    public void surroundWithATimer(@Mock ProceedingJoinPoint pjp, @Mock Timer timer, @Mock com.codahale.metrics.Timer.Context methodTimer) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        Mockito.<Class<?>>when(timer.clazz()).thenReturn(testClass);
        when(metricRegistry.timer(anyString())).thenReturn(codahaleTimer);
        when(codahaleTimer.time()).thenReturn(methodTimer);
        metricsAspect.surroundWithATimer(pjp, timer);
        verify(pjp).proceed();
        verify(methodTimer).stop();
    }

    @Test
    public void surroundWithATimerInPlugin(@Mock ProceedingJoinPoint pjp, @Mock eu.domibus.ext.domain.metrics.Timer timer, @Mock com.codahale.metrics.Timer.Context methodTimer) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        Mockito.<Class<?>>when(timer.clazz()).thenReturn(testClass);
        when(metricRegistry.timer(anyString())).thenReturn(codahaleTimer);
        when(codahaleTimer.time()).thenReturn(methodTimer);
        metricsAspect.surroundWithATimer(pjp, timer);
        verify(pjp).proceed();
        verify(methodTimer).stop();
    }

    @Test
    public void surroundWithACounter(@Mock ProceedingJoinPoint pjp, @Mock Counter timer, @Mock com.codahale.metrics.Counter counter) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        Mockito.<Class<?>>when(timer.clazz()).thenReturn(testClass);
        when(metricRegistry.counter(anyString())).thenReturn(counter);
        metricsAspect.surroundWithACounter(pjp, timer);
        verify(counter).inc();
        verify(pjp).proceed();
        verify(counter).dec();
    }

    @Test
    public void surroundWithACounterInPlugin(@Mock ProceedingJoinPoint pjp, @Mock eu.domibus.ext.domain.metrics.Counter timer, @Mock com.codahale.metrics.Counter counter) throws Throwable {
        String metricName = "MetricName";
        Class<String> testClass = String.class;
        when(timer.value()).thenReturn(metricName);
        Mockito.<Class<?>>when(timer.clazz()).thenReturn(testClass);
        when(metricRegistry.counter(anyString())).thenReturn(counter);
        metricsAspect.surroundWithACounter(pjp, timer);
        verify(counter).inc();
        verify(pjp).proceed();
        verify(counter).dec();
    }




}
