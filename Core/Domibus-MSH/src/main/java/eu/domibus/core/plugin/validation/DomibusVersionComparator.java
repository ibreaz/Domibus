package eu.domibus.core.plugin.validation;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Comparator and range validator for Domibus API/SPI version strings
 * (e.g., {@code "5.2.1"}, {@code "5.2.2-JEE10"}, {@code "5.2.2.1-JEE10-SNAPSHOT"}, {@code "6.0-SNAPSHOT"}).
 *
 * <p>The comparison and range-validation rules separate the numeric version core from platform and lifecycle qualifiers:
 * <ul>
 *   <li>Dot-separated numeric core segments are compared numerically with {@code "0"} padding for shorter versions
 *       (so {@code 5.2.2-JEE10 < 5.2.2.1-JEE10}).</li>
 *   <li>Trailing {@code -SNAPSHOT} suffixes and platform qualifiers ({@code JEE8}, {@code JEE10}) are stripped before
 *       segment evaluation, while {@link #isWithinRange(String, String, String)} enforces platform compatibility
 *       whenever both compared versions declare a platform qualifier.</li>
 *   <li>Remaining non-platform qualifiers are evaluated only when numeric core segments are equal. A non-empty
 *       qualifier sorts before an absent qualifier (e.g., {@code 5.2.2-RC1 < 5.2.2}). Qualifier tokens starting
 *       with letters are compared lexically, ignoring case, so {@code RC10 < RC2}; this is not a general Maven version ordering.</li>
 * </ul>
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
@Component
public class DomibusVersionComparator implements Comparator<String> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusVersionComparator.class);

    private static final String SNAPSHOT_SUFFIX = "-SNAPSHOT";
    private static final String QUALIFIER_SEPARATOR = "-";
    private static final String SEPARATOR_CHARS = ".-";
    private static final String ZERO_SEGMENT = "0";
    private static final String JEE_PLATFORM_PREFIX = "JEE";

    private static final Pattern DOT_SEPARATOR_PATTERN = Pattern.compile("\\.");
    private static final Pattern QUALIFIER_TOKEN_SEPARATOR_PATTERN = Pattern.compile("[.-]");
    private static final Pattern DIGIT_PREFIX_PATTERN = Pattern.compile("^(\\d+)");
    private static final Pattern PLATFORM_QUALIFIER_PATTERN = Pattern.compile("(?i)(?:^|-)JEE-?(8|10)(?=-|$)");

    /**
     * Compares two Domibus versions using the numeric-core and qualifier rules documented above.
     * Null values are ordered before non-null versions.
     *
     * @param version1 the first version string to compare
     * @param version2 the second version string to compare
     * @return a negative integer, zero, or a positive integer as the first version
     *         is less than, equal to, or greater than the second
     */
    @Override
    public int compare(String version1, String version2) {
        if (version1 == null && version2 == null) {
            LOG.debug("Both compared versions are null; returning 0.");
            return 0;
        }
        if (version1 == null) {
            LOG.debug("First version is null and second is [{}]; returning -1.", version2);
            return -1;
        }
        if (version2 == null) {
            LOG.debug("First version is [{}] and second is null; returning 1.", version1);
            return 1;
        }

        String sanitizedVersion1 = sanitizeVersion(version1);
        String sanitizedVersion2 = sanitizeVersion(version2);

        int coreComparison = compareSegments(StringUtils.substringBefore(sanitizedVersion1, QUALIFIER_SEPARATOR),
                StringUtils.substringBefore(sanitizedVersion2, QUALIFIER_SEPARATOR), DOT_SEPARATOR_PATTERN);
        if (coreComparison != 0) {
            LOG.trace("Numeric core comparison between [{}] and [{}] returned [{}].", version1, version2, coreComparison);
            return coreComparison;
        }
        return compareQualifiers(StringUtils.substringAfter(sanitizedVersion1, QUALIFIER_SEPARATOR),
                StringUtils.substringAfter(sanitizedVersion2, QUALIFIER_SEPARATOR));
    }

    /**
     * Checks whether a version string is platform-compatible and within the inclusive {@code [minVersion, maxVersion]} range.
     *
     * @param version    the component version string to validate
     * @param minVersion the minimum supported version (optional; skipped when blank)
     * @param maxVersion the maximum supported version (optional; skipped when blank)
     * @return {@code true} if the version is platform-compatible and within the configured boundaries, {@code false} otherwise
     */
    public boolean isWithinRange(String version, String minVersion, String maxVersion) {
        if (hasNoVersionSegments(version)) {
            LOG.debug("Version [{}] is blank or contains no version segments after sanitization.", version);
            return false;
        }
        if (hasIncompatibleRangeBounds(minVersion, maxVersion)) {
            LOG.debug("Range bounds [{}, {}] declare incompatible platform qualifiers.", minVersion, maxVersion);
            return false;
        }
        return isCompatibleWithBound(version, minVersion, true) && isCompatibleWithBound(version, maxVersion, false);
    }

    /**
     * Checks an optional inclusive bound and rejects a declared platform mismatch before comparing numbers.
     */
    private boolean isCompatibleWithBound(String version, String bound, boolean minimumBound) {
        String boundName = minimumBound ? "minimum" : "maximum";
        if (StringUtils.isBlank(bound)) {
            LOG.debug("Skipping {} bound check for version [{}]: bound is blank.", boundName, version);
            return true;
        }
        if (!arePlatformsCompatible(version, bound)) {
            LOG.debug("Version [{}] has an incompatible platform qualifier for {} bound [{}].", version, boundName, bound);
            return false;
        }
        int comparison = compare(version, bound);
        boolean outsideBound = minimumBound ? comparison < 0 : comparison > 0;
        if (outsideBound) {
            LOG.debug("Version [{}] is outside {} bound [{}].", version, boundName, bound);
            return false;
        }
        return true;
    }

    /**
     * Detects absent versions, including strings containing only stripped qualifiers.
     */
    private boolean hasNoVersionSegments(String version) {
        return StringUtils.isBlank(version) || StringUtils.isBlank(sanitizeVersion(version));
    }

    /**
     * Rejects a range whose two explicit platform qualifiers disagree.
     */
    private boolean hasIncompatibleRangeBounds(String minVersion, String maxVersion) {
        return StringUtils.isNotBlank(minVersion)
                && StringUtils.isNotBlank(maxVersion)
                && !arePlatformsCompatible(minVersion, maxVersion);
    }

    /**
     * Allows unqualified versions; otherwise both declared platforms must match.
     */
    private boolean arePlatformsCompatible(String version1, String version2) {
        String platform1 = extractPlatformQualifier(version1);
        String platform2 = extractPlatformQualifier(version2);
        return platform1 == null || platform2 == null || platform1.equals(platform2);
    }

    /**
     * Extracts a supported JEE platform independently of its position after the numeric core.
     */
    private String extractPlatformQualifier(String version) {
        Matcher matcher = PLATFORM_QUALIFIER_PATTERN.matcher(stripSnapshotSuffix(version));
        if (!matcher.find()) {
            LOG.debug("Version [{}] declares no platform qualifier; platform matching is not required for this version.", version);
            return null;
        }
        return JEE_PLATFORM_PREFIX + matcher.group(1);
    }

    /**
     * Removes platform and snapshot markers before numeric and remaining-qualifier comparison.
     */
    private String sanitizeVersion(String version) {
        String withoutSnapshot = stripSnapshotSuffix(version);
        String withoutPlatform = PLATFORM_QUALIFIER_PATTERN.matcher(withoutSnapshot).replaceAll("");
        return StringUtils.strip(withoutPlatform, SEPARATOR_CHARS);
    }

    /**
     * Removes the terminal snapshot marker without treating it as a numeric version segment.
     */
    private String stripSnapshotSuffix(String version) {
        return StringUtils.removeEndIgnoreCase(version.trim(), SNAPSHOT_SUFFIX);
    }

    /**
     * Places an absent qualifier after a non-empty one; compares remaining tokens lexically or by numeric prefix.
     */
    private int compareQualifiers(String qualifier1, String qualifier2) {
        if (StringUtils.isEmpty(qualifier1) && StringUtils.isEmpty(qualifier2)) {
            LOG.trace("Neither version declares an additional qualifier; returning 0.");
            return 0;
        }
        if (StringUtils.isEmpty(qualifier1)) {
            LOG.trace("First version has no qualifier while second has [{}]; release version is newer.", qualifier2);
            return 1;
        }
        if (StringUtils.isEmpty(qualifier2)) {
            LOG.trace("First version has qualifier [{}] while second has none; pre-release version is older.", qualifier1);
            return -1;
        }
        return compareSegments(qualifier1, qualifier2, QUALIFIER_TOKEN_SEPARATOR_PATTERN);
    }

    /**
     * Compares token groups with trailing zero padding, so a missing patch segment equals zero.
     */
    private int compareSegments(String segmentGroup1, String segmentGroup2, Pattern separatorPattern) {
        String[] segments1 = separatorPattern.split(segmentGroup1);
        String[] segments2 = separatorPattern.split(segmentGroup2);

        int maxLength = Math.max(segments1.length, segments2.length);
        for (int i = 0; i < maxLength; i++) {
            String segment1 = getSegmentOrZero(segments1, i);
            String segment2 = getSegmentOrZero(segments2, i);

            int segmentComparison = compareTokens(segment1, segment2);
            if (segmentComparison != 0) {
                LOG.trace("Segment comparison between [{}] and [{}] at index [{}] returned [{}].",
                        segment1, segment2, i, segmentComparison);
                return segmentComparison;
            }
        }
        return 0;
    }

    /**
     * Supplies the zero value for an omitted trailing version segment.
     */
    private String getSegmentOrZero(String[] segments, int index) {
        return index < segments.length ? segments[index] : ZERO_SEGMENT;
    }

    /**
     * Compares differing numeric prefixes first, then preserves the case-insensitive token ordering.
     */
    private int compareTokens(String token1, String token2) {
        Integer leadingNumber1 = parseLeadingInteger(token1);
        Integer leadingNumber2 = parseLeadingInteger(token2);

        if (leadingNumber1 != null && leadingNumber2 != null) {
            int numericComparison = leadingNumber1.compareTo(leadingNumber2);
            if (numericComparison != 0) {
                LOG.trace("Numeric token comparison between [{}] and [{}] returned [{}].",
                        token1, token2, numericComparison);
                return numericComparison;
            }
        }
        return token1.compareToIgnoreCase(token2);
    }

    /**
     * Returns a representable numeric prefix, or null when lexical comparison is required.
     */
    private Integer parseLeadingInteger(String token) {
        if (StringUtils.isBlank(token)) {
            LOG.trace("Token is blank; skipping leading integer parse.");
            return null;
        }
        Matcher matcher = DIGIT_PREFIX_PATTERN.matcher(token);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                LOG.debug("Token [{}] numeric prefix exceeds Integer bounds; falling back to lexical comparison.", token, e);
                return null;
            }
        }
        LOG.trace("Token [{}] does not start with digits; falling back to lexical comparison.", token);
        return null;
    }
}
