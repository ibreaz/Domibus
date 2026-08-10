package eu.domibus.core.plugin.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit test for DomibusVersionComparator algorithm.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
public class DomibusVersionComparatorTest {

    private DomibusVersionComparator comparator;

    @BeforeEach
    public void setUp() {
        comparator = new DomibusVersionComparator();
    }

    @Test
    public void testEqualVersions() {
        assertEquals(0, comparator.compare("5.2.1", "5.2.1"));
        assertEquals(0, comparator.compare("5.2.4-SNAPSHOT", "5.2.4"));
    }

    @Test
    public void testVersionComparison() {
        assertTrue(comparator.compare("5.2.1", "5.2.2") < 0);
        assertTrue(comparator.compare("5.2.4", "5.2.1") > 0);
        assertTrue(comparator.compare("6.0", "5.2.4") > 0);
        assertTrue(comparator.compare("1.3.0.1", "5.2.4") < 0);
    }

    @Test
    public void testIsWithinRange() {
        assertTrue(comparator.isWithinRange("5.2.1", "5.2.1", "5.2.4"));
        assertTrue(comparator.isWithinRange("5.2.2", "5.2.1", "5.2.4"));
        assertTrue(comparator.isWithinRange("5.2.4", "5.2.1", "5.2.4"));
        assertFalse(comparator.isWithinRange("5.2.0", "5.2.1", "5.2.4"));
        assertFalse(comparator.isWithinRange("6.0", "5.2.1", "5.2.4"));
    }

    @Test
    public void testNullOrBlank() {
        assertFalse(comparator.isWithinRange(null, "5.2.1", "5.2.4"));
        assertFalse(comparator.isWithinRange("", "5.2.1", "5.2.4"));
    }
}
