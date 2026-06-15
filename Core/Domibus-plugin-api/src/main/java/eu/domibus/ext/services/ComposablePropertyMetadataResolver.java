package eu.domibus.ext.services;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ComposablePropertyMetadataResolver {

    private static final Pattern COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN = Pattern.compile("\\[[^\\]]+]");

    public boolean matchesComposableChildPrototype(String propertyName, String propertyTemplate) {
        return containsComposableSegmentPlaceholder(propertyTemplate)
                && propertyName.matches(toComposableChildRegex(propertyTemplate));
    }

    public boolean containsComposableSegmentPlaceholder(String propertyTemplate) {
        return COMPOSABLE_SEGMENT_PLACEHOLDER_PATTERN.matcher(propertyTemplate).find();
    }

    public <T> T getMatchingValue(Map<String, T> knownProperties, String propertyName) {
        T exactValue = knownProperties.get(propertyName);
        if (exactValue != null) {
            return exactValue;
        }

        Optional<String> matchingTemplate = findMatchingTemplate(knownProperties.keySet(), propertyName);
        return matchingTemplate.map(knownProperties::get).orElse(null);
    }

    public Optional<String> findMatchingTemplate(Iterable<String> propertyTemplates, String propertyName) {
        for (String propertyTemplate : propertyTemplates) {
            if (matchesComposableChildPrototype(propertyName, propertyTemplate)) {
                return Optional.of(propertyTemplate);
            }
        }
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
        return regex.toString();
    }
}