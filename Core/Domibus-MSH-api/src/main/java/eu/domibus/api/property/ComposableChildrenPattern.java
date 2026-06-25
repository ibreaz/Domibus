package eu.domibus.api.property;

/**
 * Declares the exact runtime shape of the concrete child properties that can exist below a
 * composable parent metadata entry.
 *
 * The enum also exposes the few pattern-specific behaviors needed by the eager materialization
 * logic, so callers can avoid scattering the same branching rules across multiple services.
 */
public enum ComposableChildrenPattern {
    /**
        * Concrete properties have the form {@code parent.child}.
        * Example: {@code domibus.jms.activemq.broker.url} under parent {@code domibus.jms.activemq}.
     */
    DIRECT_CHILDREN(false, false, false),

    /**
     * Declared child prototypes have the form {@code parent.[key].child}, where {@code [key]}
     * is a placeholder segment materialized from runtime-discovered nested keys.
        * Example: declared prototype {@code domibus.security.profile.[key].key.private.sign.password}
        * materialized as {@code domibus.security.profile.rsa.key.private.sign.password}.
     */
    TEMPLATE_KEYED_CHILDREN(true, true, false) {
        @Override
        public String getChildInputAlias(String childName, String nameSeparator) {
            if (childName == null) {
                return null;
            }

            int separatorIndex = childName.indexOf(nameSeparator);
            if (separatorIndex < 0) {
                return childName;
            }

            return childName.substring(separatorIndex + nameSeparator.length());
        }
    },

    /**
     * Declared metadata has the form {@code parent.[placeholder]}, where the placeholder itself
     * is the concrete leaf. In this shape the parent metadata acts as the fallback prototype when
     * no more specific child prototype exists.
        * Example: declared template {@code domibus.entityManagerFactory.jpa.property.[propertyName]}
        * materialized as {@code domibus.entityManagerFactory.jpa.property.hibernate.dialect}.
     */
    DIRECT_LEAF_TEMPLATE(true, false, true);

    private final boolean templatePrototypeLookup;
    private final boolean materializeConcreteKeyNode;
    private final boolean fallbackToParentPrototype;

    ComposableChildrenPattern(boolean templatePrototypeLookup,
                              boolean materializeConcreteKeyNode,
                              boolean fallbackToParentPrototype) {
        this.templatePrototypeLookup = templatePrototypeLookup;
        this.materializeConcreteKeyNode = materializeConcreteKeyNode;
        this.fallbackToParentPrototype = fallbackToParentPrototype;
    }

    public boolean usesTemplatePrototypeLookup() {
        return templatePrototypeLookup;
    }

    public boolean materializesConcreteKeyNode() {
        return materializeConcreteKeyNode;
    }

    public boolean fallsBackToParentPrototype() {
        return fallbackToParentPrototype;
    }

    public String getChildInputAlias(String childName, String nameSeparator) {
        return childName;
    }

    public String buildNestedChildName(String suffix, String childPrototypeName, String nameSeparator) {
        if (suffix == null || childPrototypeName == null) {
            return null;
        }

        if (usesTemplatePrototypeLookup()) {
            return childPrototypeName.replaceFirst("\\[[^\\]]+]", suffix);
        }

        return suffix + nameSeparator + childPrototypeName;
    }

    public boolean matchesMaterializedChildName(String childName, String suffix, String nameSeparator) {
        if (childName == null || suffix == null) {
            return false;
        }

        return childName.equals(suffix) || childName.startsWith(suffix + nameSeparator);
    }

    public String getDynamicKey(String nestedProperty, String nameSeparator) {
        if (nestedProperty == null) {
            return null;
        }

        int firstSeparatorIndex = nestedProperty.indexOf(nameSeparator);
        if (firstSeparatorIndex < 0) {
            return nestedProperty;
        }

        return nestedProperty.substring(0, firstSeparatorIndex);
    }
}