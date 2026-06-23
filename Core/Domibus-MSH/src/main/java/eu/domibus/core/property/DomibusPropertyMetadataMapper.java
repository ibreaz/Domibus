package eu.domibus.core.property;

import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import eu.domibus.web.rest.ro.DomibusPropertyRO;
import eu.domibus.web.rest.ro.DomibusPropertyTypeRO;
import eu.domibus.web.rest.ro.PropertyFilterRequestRO;
import org.mapstruct.InheritInverseConfiguration;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface DomibusPropertyMetadataMapper {

    //cloning mappings
    DomibusPropertyMetadata clonePropertyMetadata(DomibusPropertyMetadata src);

    default DomibusPropertyRO propertyApiToPropertyRO(DomibusProperty entity) {
        DomibusPropertyRO res = propertyMetadataApiToPropertyRO(entity.getMetadata());
        res.setValue(entity.getValue());
        res.setUsedValue(entity.getUsedValue());
        return res;
    }

    @Mapping(target = "usageText", expression = "java( meta.getUsageText() )")
    @Mapping(target = "childProperty", expression = "java( meta.isChildProperty() )")
    @Mapping(target = "parentName", expression = "java( meta.getParentName() )")
    @Mapping(target = "childName", expression = "java( meta.getChildName() )")
    DomibusPropertyRO propertyMetadataApiToPropertyRO(DomibusPropertyMetadata meta);

    default DomibusPropertyRO.ComposableChildrenPattern composableChildrenPatternToPropertyRO(DomibusPropertyMetadata.ComposableChildrenPattern source) {
        if (source == null) {
            return DomibusPropertyRO.ComposableChildrenPattern.DIRECT_CHILDREN;
        }
        return DomibusPropertyRO.ComposableChildrenPattern.valueOf(source.name());
    }

    default DomibusPropertyMetadataDTO.ComposableChildrenPattern composableChildrenPatternToPropertyMetadataDTO(DomibusPropertyMetadata.ComposableChildrenPattern source) {
        if (source == null) {
            return DomibusPropertyMetadataDTO.ComposableChildrenPattern.DIRECT_CHILDREN;
        }
        return DomibusPropertyMetadataDTO.ComposableChildrenPattern.valueOf(source.name());
    }

    default DomibusPropertyMetadata.ComposableChildrenPattern propertyMetadataDTOComposableChildrenPatternToPropertyMetadata(DomibusPropertyMetadataDTO.ComposableChildrenPattern source) {
        if (source == null) {
            return DomibusPropertyMetadata.ComposableChildrenPattern.DIRECT_CHILDREN;
        }
        return DomibusPropertyMetadata.ComposableChildrenPattern.valueOf(source.name());
    }

    default DomibusPropertyTypeRO domibusPropertyMetadataTypeTOdomibusPropertyTypeRO(DomibusPropertyMetadata.Type type){
        return new DomibusPropertyTypeRO(type.name(), type.getRegularExpression());
    }

    @InheritInverseConfiguration
    @Mapping(target = "parent", ignore = true)
    DomibusPropertyMetadata propertyMetadataDTOTopropertyMetadata(DomibusPropertyMetadataDTO src);

    DomibusPropertyMetadataDTO propertyMetadataToPropertyMetadataDTO(DomibusPropertyMetadata src);

    DomibusPropertiesFilter domibusPropertyFilterRequestTOdomibusPropertiesFilter(PropertyFilterRequestRO source);

    List<DomibusPropertyRO> domibusPropertyListToDomibusPropertyROList(List<DomibusProperty> domibusPropertyList);

    List<DomibusPropertyTypeRO> domibusPropertyMetadataTypeListToDomibusPropertyTypeROList(List<DomibusPropertyMetadata.Type> domibusPropertyMetadataTypeList);
}
