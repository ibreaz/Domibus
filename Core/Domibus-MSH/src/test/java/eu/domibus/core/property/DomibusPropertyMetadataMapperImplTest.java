package eu.domibus.core.property;

import eu.domibus.api.property.ComposableChildrenPattern;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.web.rest.ro.DomibusPropertyRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_SECURITY_PROFILE;

public class DomibusPropertyMetadataMapperImplTest {

    private final DomibusPropertyMetadataMapper mapper = new DomibusPropertyMetadataMapperImpl();

    @Test
    public void propertyMetadataApiToPropertyRO_mapsChildMetadata() {
        DomibusPropertyMetadata parentMetadata = new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE,
                eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        DomibusPropertyMetadata declaredChildMetadata = new DomibusPropertyMetadata("enabled", DomibusPropertyMetadata.Type.BOOLEAN, parentMetadata);
        DomibusPropertyMetadata concreteChildMetadata = new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE + ".rsa.enabled", declaredChildMetadata);

        DomibusPropertyRO propertyRO = mapper.propertyMetadataApiToPropertyRO(concreteChildMetadata);

        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE + ".rsa.enabled", propertyRO.getName());
        Assertions.assertTrue(propertyRO.isChildProperty());
        Assertions.assertEquals(DOMIBUS_SECURITY_PROFILE, propertyRO.getParentName());
        Assertions.assertEquals("rsa.enabled", propertyRO.getChildName());
        Assertions.assertEquals(DomibusPropertyMetadata.Type.BOOLEAN.name(), propertyRO.getType());
        Assertions.assertEquals(DomibusPropertyRO.ComposableChildrenPattern.DIRECT_CHILDREN, propertyRO.getComposableChildrenPattern());
    }

    @Test
    public void propertyMetadataToPropertyMetadataDTO_mapsComposableChildrenPattern() {
        DomibusPropertyMetadata metadata = new DomibusPropertyMetadata(DOMIBUS_SECURITY_PROFILE,
                eu.domibus.api.property.Module.MSH, true, DomibusPropertyMetadata.Usage.DOMAIN, true, false, false, true);
        metadata.setComposableChildrenPattern(ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN);

        DomibusPropertyMetadataDTO dto = mapper.propertyMetadataToPropertyMetadataDTO(metadata);

        Assertions.assertEquals(DomibusPropertyMetadataDTO.ComposableChildrenPattern.TEMPLATE_KEYED_CHILDREN, dto.getComposableChildrenPattern());
    }
}