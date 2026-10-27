package eu.domibus.web.rest.ro;

/**
 * Describes one declared child-property metadata entry that can be materialized under a composable parent property.
 */
public class ChildPropertyMetadataRO {

    private String name;

    private String type;

    private String title;

    private String description;

    private boolean encrypted;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isEncrypted() {
        return encrypted;
    }

    public void setEncrypted(boolean encrypted) {
        this.encrypted = encrypted;
    }
}