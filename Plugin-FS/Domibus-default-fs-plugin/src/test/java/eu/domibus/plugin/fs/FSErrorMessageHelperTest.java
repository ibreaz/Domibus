package eu.domibus.plugin.fs;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSErrorMessageHelperTest {

    @InjectMocks
    private FSErrorMessageHelper instance;

    @Test
    @Disabled("EDELIVERY-16641")
    public void buildErrorMessageWithErrorDetailsTest() {

        final String errorDetail = null;

//        when(instance.buildErrorMessage(null, null, null, null, null, null)).thenReturn(any);

        Assertions.assertNull(instance.buildErrorMessage(errorDetail));

    }

    @Test
    public void testbuildErrorMessage() {
        final String errorCode = "DOM_001";
        final String errorDetail = "Error";
        final String messageId = "messageId";
        final String mshRole = "mshRole";
        final String notified = "notified";
        final String timestamp = null;

        Assertions.assertNotNull(instance.buildErrorMessage(errorCode, errorDetail, messageId, mshRole, notified, timestamp));
    }

}