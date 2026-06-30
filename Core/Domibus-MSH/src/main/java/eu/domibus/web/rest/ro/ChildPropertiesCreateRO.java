package eu.domibus.web.rest.ro;

import java.util.ArrayList;
import java.util.List;

/**
 * Request payload for creating a new concrete child-property set under a composable parent property.
 */
public class ChildPropertiesCreateRO {

    private String suffix;

    private List<PropertyValueRO> properties = new ArrayList<>();

    public String getSuffix() {
        return suffix;
    }

    public void setSuffix(String suffix) {
        this.suffix = suffix;
    }

    public List<PropertyValueRO> getProperties() {
        return properties;
    }

    public void setProperties(List<PropertyValueRO> properties) {
        this.properties = properties == null ? new ArrayList<>() : properties;
    }

    public static class PropertyValueRO {

        private String name;

        private String value;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }
}