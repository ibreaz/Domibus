package eu.domibus.core.plugin.validation;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A utility comparator for Maven-style version strings (e.g., "5.2.1", "5.2.2-SNAPSHOT", "1.3.0.1", "6.0").
 * It splits version strings into tokens using dot (.) or hyphen (-) separators, parses leading numeric parts
 * of tokens, and compares them segment by segment.
 *
 * <p>The comparison logic follows semantic versioning rules:
 * <ul>
 *   <li>Numeric tokens are compared numerically (e.g., 10 &gt; 2).</li>
 *   <li>Alphanumeric or qualifier tokens fall back to case-insensitive alphabetical comparison.</li>
 *   <li>Shorter version strings are padded with "0" tokens for segment-by-segment comparison parity.</li>
 *   <li>"SNAPSHOT" suffixes are sanitized before segment evaluation to align core version numbers.</li>
 * </ul>
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Component
public class DomibusVersionComparator implements Comparator<String> {

    private static final Pattern DIGIT_PREFIX_PATTERN = Pattern.compile("^(\\d+)");

    /**
     * Compares two Maven version strings segment-by-segment.
     * Evaluates nulls cleanly (null is considered less than any non-null version).
     *
     * @param v1 the first version string to compare
     * @param v2 the second version string to compare
     * @return a negative integer, zero, or a positive integer as the first argument
     *         is less than, equal to, or greater than the second.
     */
    @Override
    public int compare(String v1, String v2) {
        if (v1 == null && v2 == null) {
            return 0;
        }
        if (v1 == null) {
            return -1;
        }
        if (v2 == null) {
            return 1;
        }

        String cleanV1 = sanitizeVersion(v1);
        String cleanV2 = sanitizeVersion(v2);

        String[] parts1 = cleanV1.split("[\\.-]");
        String[] parts2 = cleanV2.split("[\\.-]");

        int maxLength = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < maxLength; i++) {
            String p1 = i < parts1.length ? parts1[i] : "0";
            String p2 = i < parts2.length ? parts2[i] : "0";

            int cmp = compareTokens(p1, p2);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    /**
     * Asserts whether a given version string is within the inclusive boundaries of a min and max version range.
     *
     * @param version the version string to validate
     * @param minVersion the minimum supported version (optional, ignored if blank)
     * @param maxVersion the maximum supported version (optional, ignored if blank)
     * @return {@code true} if the version is within the defined boundaries, {@code false} otherwise
     */
    public boolean isWithinRange(String version, String minVersion, String maxVersion) {
        if (StringUtils.isBlank(version)) {
            return false;
        }
        if (StringUtils.isNotBlank(minVersion) && compare(version, minVersion) < 0) {
            return false;
        }
        if (StringUtils.isNotBlank(maxVersion) && compare(version, maxVersion) > 0) {
            return false;
        }
        return true;
    }

    /**
     * Sanitizes raw version strings by trimming spaces and removing trailing Maven snapshot qualifiers.
     *
     * @param version the raw version string
     * @return the sanitized version string
     */
    private String sanitizeVersion(String version) {
        String trimmed = version.trim();
        // Remove trailing SNAPSHOT or qualifiers if needed for version numeric core
        if (trimmed.endsWith("-SNAPSHOT")) {
            trimmed = trimmed.substring(0, trimmed.indexOf("-SNAPSHOT"));
        }
        return trimmed;
    }

    /**
     * Compares two segments/tokens of a version string.
     * Attempts to parse and compare leading integers numerically first, falling back to case-insensitive
     * string comparison if either token is non-numeric.
     *
     * @param token1 the first token segment
     * @param token2 the second token segment
     * @return negative, zero, or positive integer comparison result
     */
    private int compareTokens(String token1, String token2) {
        Integer n1 = parseLeadingInteger(token1);
        Integer n2 = parseLeadingInteger(token2);

        if (n1 != null && n2 != null) {
            int numCmp = n1.compareTo(n2);
            if (numCmp != 0) {
                return numCmp;
            }
        }
        return token1.compareToIgnoreCase(token2);
    }

    /**
     * Parses the leading numeric prefix of a token segment.
     *
     * @param token the token segment string
     * @return the parsed Integer, or {@code null} if the token does not start with digits
     */
    private Integer parseLeadingInteger(String token) {
        if (StringUtils.isBlank(token)) {
            return null;
        }
        Matcher matcher = DIGIT_PREFIX_PATTERN.matcher(token);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
