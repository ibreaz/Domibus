package eu.domibus.ext.services;

import eu.domibus.logging.DomibusLoggerFactory;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ComposablePropertyMetadataResolver {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(ComposablePropertyMetadataResolver.class);

    private static final Pattern COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN = Pattern.compile("\\[[^\\]]+]");

    /**
     * Checks whether a concrete property name matches a declared child-property template
     * that contains one or more composable placeholders such as {@code [ruleName]}.
     */
    public boolean matchesComposableChildPrototype(String propertyName, String propertyTemplate) {
        return getTemplateSpecificity(propertyName, propertyTemplate) >= 0;
    }

    /**
     * Detects whether a property template contains at least one composable placeholder segment.
     */
    public boolean containsComposableSegmentPlaceholder(String propertyTemplate) {
        boolean containsPlaceholder = COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(propertyTemplate).find();
        LOG.debug("Returning [{}] from containsComposableSegmentPlaceholder for property template [{}].", containsPlaceholder, propertyTemplate);
        return containsPlaceholder;
    }

    /**
     * Resolves a property first by exact key and then by a matching composable template.
     */
    public <T> T getMatchingValue(Map<String, T> knownProperties, String propertyName) {
        T exactValue = knownProperties.get(propertyName);
        if (exactValue != null) {
            LOG.debug("Returning exact matching value for property [{}].", propertyName);
            return exactValue;
        }

        Optional<String> matchingTemplate = findMatchingTemplate(knownProperties.keySet(), propertyName);
        T resolvedValue = matchingTemplate.map(knownProperties::get).orElse(null);
        LOG.debug("Returning [{}] from getMatchingValue for property [{}] using matching template [{}].",
                resolvedValue != null ? "resolved value" : "null", propertyName, matchingTemplate.orElse(null));
        return resolvedValue;
    }

    /**
     * Returns the most specific declared template that matches the provided concrete property name.
     */
    public Optional<String> findMatchingTemplate(Iterable<String> propertyTemplates, String propertyName) {
        List<String> matchingTemplates = new ArrayList<>();
        for (String propertyTemplate : propertyTemplates) {
            if (matchesComposableChildPrototype(propertyName, propertyTemplate)) {
                matchingTemplates.add(propertyTemplate);
            }
        }

        if (matchingTemplates.isEmpty()) {
            LOG.debug("Returning empty matching template for property [{}].", propertyName);
            return Optional.empty();
        }

        matchingTemplates.sort(Comparator
                .comparingInt((String propertyTemplate) -> getTemplateSpecificity(propertyName, propertyTemplate))
                .reversed()
                .thenComparingInt(String::length)
                .reversed());

        String bestMatch = matchingTemplates.get(0);
        if (matchingTemplates.size() > 1) {
            String secondBestMatch = matchingTemplates.get(1);
            int bestSpecificity = getTemplateSpecificity(propertyName, bestMatch);
            int secondBestSpecificity = getTemplateSpecificity(propertyName, secondBestMatch);
            if (bestSpecificity == secondBestSpecificity && bestMatch.length() == secondBestMatch.length()) {
                throw new IllegalStateException("Ambiguous composable property templates [" + bestMatch + "] and ["
                        + secondBestMatch + "] for property [" + propertyName + "]");
            }
        }

        LOG.debug("Returning best matching template [{}] for property [{}].", bestMatch, propertyName);
        return Optional.of(bestMatch);
    }

    protected int getTemplateSpecificity(String propertyName, String propertyTemplate) {
        if (!containsComposableSegmentPlaceholder(propertyTemplate)) {
            return -1;
        }

        String[] propertySegments = propertyName.split("\\.");
        String[] templateSegments = propertyTemplate.split("\\.");
        if (propertySegments.length != templateSegments.length) {
            return -1;
        }

        int literalSegments = 0;
        for (int index = 0; index < templateSegments.length; index++) {
            String templateSegment = templateSegments[index];
            String propertySegment = propertySegments[index];

            if (isComposablePlaceholderSegment(templateSegment)) {
                continue;
            }

            if (!templateSegment.equals(propertySegment)) {
                return -1;
            }

            literalSegments++;
        }

        return literalSegments;
    }

    protected boolean isComposablePlaceholderSegment(String templateSegment) {
        return COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(templateSegment).matches();
    }

    /**
     * Converts a template like {@code wsplugin.push.rules.[ruleName].endpoint} into a regex
     * that matches concrete child-property names while keeping non-placeholder segments literal.
     */
    protected String toComposableChildRegex(String propertyTemplate) {
        Matcher matcher = COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(propertyTemplate);
        StringBuilder regex = new StringBuilder();
        int lastIndex = 0;

        while (matcher.find()) {
            regex.append(Pattern.quote(propertyTemplate.substring(lastIndex, matcher.start())));
            regex.append("[^.]+");
            lastIndex = matcher.end();
        }

        regex.append(Pattern.quote(propertyTemplate.substring(lastIndex)));
        String resolvedRegex = regex.toString();
        LOG.debug("Returning composable child regex [{}] for property template [{}].", resolvedRegex, propertyTemplate);
        return resolvedRegex;
    }
}