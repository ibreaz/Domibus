package eu.domibus.core.proxy;

import org.apache.cxf.transport.http.PatternBuilder;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PatternBuilderTest {

    @Test
    public void nonProxyHosts_pipeSeparated_matchesEachHost() {
        Pattern pattern = PatternBuilder.build("localhost|127.0.0.1");

        assertTrue(pattern.matcher("localhost").matches());
        assertTrue(pattern.matcher("127.0.0.1").matches());
    }

    @Test
    public void nonProxyHosts_spaceSeparated_doesNotMatchIndividualHosts() {
        Pattern pattern = PatternBuilder.build("localhost 127.0.0.1");

        // Space is a literal character in the regex — individual hostnames do not match
        assertFalse(pattern.matcher("localhost").matches());
        assertFalse(pattern.matcher("127.0.0.1").matches());
    }
}
