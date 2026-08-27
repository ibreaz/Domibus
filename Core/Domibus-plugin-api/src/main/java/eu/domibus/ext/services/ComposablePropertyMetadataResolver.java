package eu.domibus.ext.services;

import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import eu.domibus.logging.DomibusLoggerFactory;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ComposablePropertyMetadataResolver {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(ComposablePropertyMetadataResolver.class);

    private static final Pattern COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN = Pattern.compile("\\[[^.\\[\\]]+]");
    private static final Pattern COMPOSABLE_PLACEHOLDER_SEGMENT_IN_PROPERTY_PATTERN = Pattern.compile("(?:^|\\.)\\[[^.\\[\\]]+](?:\\.|$)");
    private static final Comparator<String> DESCENDING_LENGTH_COMPARATOR = Comparator.comparingInt(String::length).reversed();

    private final ConcurrentMap<String, Pattern> composableChildRegexCache = new ConcurrentHashMap<>();

    /**
     * Checks whether a concrete property name matches a declared child-property template
     * that contains one or more composable placeholders such as {@code [ruleName]}.
     */
    public boolean matchesComposableChildPrototype(String propertyName, String propertyTemplate) {
        if (!containsComposableSegmentPlaceholder(propertyTemplate)) {
            LOG.trace("Returning [false] from matchesComposableChildPrototype for property [{}] and template [{}] because the template does not contain a composable placeholder segment.", propertyName, propertyTemplate);
            return false;
        }
        if (!toComposableChildRegex(propertyTemplate).matcher(propertyName).matches()) {
            LOG.trace("Returning [false] from matchesComposableChildPrototype for property [{}] and template [{}] because the compiled composable child regex does not match.", propertyName, propertyTemplate);
            return false;
        }

        int templateSpecificity = getTemplateSpecificity(propertyName, propertyTemplate);
        boolean matchesTemplate = templateSpecificity >= 0;
        LOG.trace("Returning [{}] from matchesComposableChildPrototype for property [{}] and template [{}] with specificity [{}].",
                matchesTemplate, propertyName, propertyTemplate, templateSpecificity);
        return matchesTemplate;
    }

    /**
     * Detects whether a property template contains at least one composable placeholder segment.
     */
    public boolean containsComposableSegmentPlaceholder(String propertyTemplate) {
        boolean containsPlaceholder = propertyTemplate != null
                && COMPOSABLE_PLACEHOLDER_SEGMENT_IN_PROPERTY_PATTERN.matcher(propertyTemplate).find();
        LOG.trace("Returning [{}] from containsComposableSegmentPlaceholder for property template [{}].", containsPlaceholder, propertyTemplate);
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
                LOG.trace("Adding matching template [{}] for property [{}].", propertyTemplate, propertyName);
                matchingTemplates.add(propertyTemplate);
            } else {
                LOG.trace("Skipping non-matching template [{}] for property [{}].", propertyTemplate, propertyName);
            }
        }

        LOG.debug("Collected matching templates [{}] for property [{}].", matchingTemplates, propertyName);

        if (matchingTemplates.isEmpty()) {
            LOG.debug("Returning empty matching template for property [{}].", propertyName);
            return Optional.empty();
        }

        Comparator<String> templatePriorityComparator = Comparator
                .comparingInt((String propertyTemplate) -> getTemplateSpecificity(propertyName, propertyTemplate))
                .reversed()
                .thenComparing(DESCENDING_LENGTH_COMPARATOR);
        matchingTemplates.sort(templatePriorityComparator);

        String bestMatch = matchingTemplates.get(0);
        if (matchingTemplates.size() > 1) {
            LOG.debug("Taking multi-match branch in findMatchingTemplate for property [{}] with sorted templates [{}].",
                    propertyName, matchingTemplates);
            String secondBestMatch = matchingTemplates.get(1);
            int bestSpecificity = getTemplateSpecificity(propertyName, bestMatch);
            int secondBestSpecificity = getTemplateSpecificity(propertyName, secondBestMatch);
            if (bestSpecificity == secondBestSpecificity && bestMatch.length() == secondBestMatch.length()) {
                String errorMessage = "Ambiguous composable property templates [" + bestMatch + "] and ["
                        + secondBestMatch + "] for property [" + propertyName + "]";
                LOG.debug("Throwing DomibusPropertyExtException from findMatchingTemplate for property [{}] because [{}].", propertyName, errorMessage);
                throw new DomibusPropertyExtException(errorMessage);
            }
        }

        LOG.debug("Returning best matching template [{}] for property [{}].", bestMatch, propertyName);
        return Optional.of(bestMatch);
    }

    protected int getTemplateSpecificity(String propertyName, String propertyTemplate) {
        String[] propertySegments = propertyName.split("\\.");
        String[] templateSegments = propertyTemplate.split("\\.");
        if (propertySegments.length != templateSegments.length) {
            LOG.debug("Returning [-1] from getTemplateSpecificity for property [{}] and template [{}] because the segment counts differ.", propertyName, propertyTemplate);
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
                LOG.debug("Returning [-1] from getTemplateSpecificity for property [{}] and template [{}] because segment [{}] differs: property [{}], template [{}].",
                        propertyName, propertyTemplate, index, propertySegment, templateSegment);
                return -1;
            }

            literalSegments++;
        }

        LOG.debug("Returning [{}] from getTemplateSpecificity for property [{}] and template [{}].", literalSegments, propertyName, propertyTemplate);
        return literalSegments;
    }

    protected boolean isComposablePlaceholderSegment(String templateSegment) {
        return COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(templateSegment).matches();
    }

    /**
     * Converts a template like {@code wsplugin.push.rules.[ruleName].endpoint} into a regex
     * that matches concrete child-property names while keeping non-placeholder segments literal.
     */
    protected Pattern toComposableChildRegex(String propertyTemplate) {
        return composableChildRegexCache.computeIfAbsent(propertyTemplate, this::compileComposableChildRegex);
    }

    protected Pattern compileComposableChildRegex(String propertyTemplate) {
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
        LOG.debug("Compiling composable child regex [{}] for property template [{}].", resolvedRegex, propertyTemplate);
        return Pattern.compile(resolvedRegex);
    }
}
