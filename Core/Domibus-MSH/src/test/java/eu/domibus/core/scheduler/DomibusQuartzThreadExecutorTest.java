package eu.domibus.core.scheduler;

import eu.domibus.api.spring.SpringContextProvider;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;
import org.springframework.core.task.TaskExecutor;

import static eu.domibus.common.TaskExecutorConstants.DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME;
import static org.mockito.Mockito.verify;

/**
 * @author baciu
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusQuartzThreadExecutorTest {

    @InjectMocks
    DomibusQuartzThreadExecutor domibusQuartzThreadExecutor;

    @Mock
    ApplicationContext applicationContext;

    @Test
    @Disabled("EDELIVERY-16641")
    public void testExecute(final @Mock TaskExecutor taskExecutor, @Mock SpringContextProvider springContextProvider) throws Exception {
        Thread thread = new Thread();
        SpringContextProvider.getApplicationContext().getBean(DOMIBUS_LONG_RUNNING_TASK_EXECUTOR_BEAN_NAME, TaskExecutor.class);

        domibusQuartzThreadExecutor.execute(thread);
        verify(taskExecutor).execute(thread);
    }
}
