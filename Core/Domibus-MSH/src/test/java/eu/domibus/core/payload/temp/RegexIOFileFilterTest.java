package eu.domibus.core.payload.temp;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.mockito.Mockito.*;

/**
 * @author Cosmin Baciu
 * @since 4.1.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class RegexIOFileFilterTest {

    @Mock
    Pattern pattern;

    @InjectMocks
    RegexIOFileFilter regexIOFileFilter;

    @Test
    @Disabled("EDELIVERY-16641")
    public void acceptFile() {
        String myFile = "myFile";
        File file = new File(myFile);
        when(regexIOFileFilter.accept(anyString())).thenReturn(true);

        final boolean accept = regexIOFileFilter.accept(file);
        Assertions.assertTrue(accept);
        verify(regexIOFileFilter).accept(myFile);

    }

    @Test
    public void accept(@Mock Matcher matcher) {
        String myFile = "myFile";
        when(pattern.matcher(myFile)).thenReturn(matcher);
        when(matcher.matches()).thenReturn(true);

        Assertions.assertTrue(regexIOFileFilter.accept(myFile));
    }
}
