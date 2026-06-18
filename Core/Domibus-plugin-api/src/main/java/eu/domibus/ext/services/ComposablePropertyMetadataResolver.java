package eu.domibus.ext.services;

import eu.domibus.logging.DomibusLoggerFactory;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ComposablePropertyMetadataResolver {

    private static final Logger LOG = DomibusLoggerFactory.getLogger(ComposablePropertyMetadataResolver.class);

    private static final Pattern COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN = Pattern.compile("\\[[^\\]]+]");

    public boolean matchesComposableChildPrototype(String propertyName, String propertyTemplate) {
        return containsComposableSegmentPlaceholder(propertyTemplate)
                && propertyName.matches(toComposableChildRegex(propertyTemplate));
    }

    public boolean containsComposableSegmentPlaceholder(String propertyTemplate) {
        boolean containsPlaceholder = COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(propertyTemplate).find();
        LOG.debug("Returning [{}] from containsComposableSegmentPlaceholder for property template [{}].", containsPlaceholder, propertyTemplate);
        return containsPlaceholder;
    }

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

    public Optional<String> findMatchingTemplate(Iterable<String> propertyTemplates, String propertyName) {
        for (String propertyTemplate : propertyTemplates) {
            if (matchesComposableChildPrototype(propertyName, propertyTemplate)) {
                LOG.debug("Returning matching template [{}] for property [{}].", propertyTemplate, propertyName);
                return Optional.of(propertyTemplate);
            }
        }
        LOG.debug("Returning empty matching template for property [{}].", propertyName);
        return Optional.empty();
    }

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