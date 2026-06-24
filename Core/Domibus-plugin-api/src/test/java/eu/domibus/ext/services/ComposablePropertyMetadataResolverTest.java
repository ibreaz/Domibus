package eu.domibus.ext.services;

import eu.domibus.ext.exceptions.DomibusPropertyExtException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;

class ComposablePropertyMetadataResolverTest {

    private final ComposablePropertyMetadataResolver composablePropertyMetadataResolver = new ComposablePropertyMetadataResolver();

    @Test
    void containsComposableSegmentPlaceholder_acceptsWellFormedPlaceholderSegments() {
        Assertions.assertTrue(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("wsplugin.push.rules.[ruleName].endpoint"));
        Assertions.assertTrue(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("[placeholder].suffix"));
        Assertions.assertTrue(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("prefix.[placeholder]"));
    }

    @Test
    void containsComposableSegmentPlaceholder_rejectsMalformedBracketSequences() {
        Assertions.assertFalse(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("nested.]example["));
        Assertions.assertFalse(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("prefix[placeholder].suffix"));
        Assertions.assertFalse(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("prefix.[place.holder].suffix"));
        Assertions.assertFalse(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder("prefix.[placeholder.suffix"));
    }

    @Test
    void toComposableChildRegex_reusesCompiledPatternPerTemplate() {
        Pattern first = composablePropertyMetadataResolver.toComposableChildRegex("wsplugin.push.rules.[ruleName].endpoint");
        Pattern second = composablePropertyMetadataResolver.toComposableChildRegex("wsplugin.push.rules.[ruleName].endpoint");

        Assertions.assertSame(first, second);
        Assertions.assertTrue(first.matcher("wsplugin.push.rules.received_success.endpoint").matches());
    }

    @Test
    void findMatchingTemplate_prefersHigherSpecificity() {
        Assertions.assertEquals(
                "root.fixed.[key].leaf",
                composablePropertyMetadataResolver.findMatchingTemplate(
                        List.of("root.[group].[key].leaf", "root.fixed.[key].leaf"),
                        "root.fixed.value.leaf").orElseThrow());
    }

    @Test
    void findMatchingTemplate_prefersLongerTemplateWhenSpecificityIsEqual() {
        Assertions.assertEquals(
                "root.[key].leaf.suffix",
                composablePropertyMetadataResolver.findMatchingTemplate(
                        List.of("root.[key].leaf", "root.[key].leaf.suffix"),
                        "root.value.leaf.suffix").orElseThrow());
    }

    @Test
    void findMatchingTemplate_throwsDomibusPropertyExtExceptionForAmbiguousTemplates() {
        DomibusPropertyExtException exception = Assertions.assertThrows(DomibusPropertyExtException.class,
                () -> composablePropertyMetadataResolver.findMatchingTemplate(
                List.of("prefix.[first].suffix", "prefix.[third].suffix"),
                        "prefix.value.suffix"));

        Assertions.assertTrue(exception.getMessage().contains(
            "Ambiguous composable property templates [prefix.[first].suffix] and [prefix.[third].suffix] for property [prefix.value.suffix]"));
    }
}