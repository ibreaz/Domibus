package eu.domibus.core.message.mapper;

import eu.domibus.api.model.PartInfo;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

/**
 * Copies only payload-storage fields from source to managed PartInfo.
 * The mapping is strict whitelist-based to avoid touching unrelated managed state.
 * 
 * @author Ion Perpegel
 * @since 5.2.1
 */
@Mapper(componentModel = "spring")
public interface PartInfoStorageFieldsMapper {

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "compressed", expression = "java(Boolean.TRUE.equals(sourcePartInfo.getCompressed()))")
    @Mapping(target = "length", source = "length")
    @Mapping(target = "encrypted", expression = "java(Boolean.TRUE.equals(sourcePartInfo.getEncrypted()))")
    @Mapping(target = "payloadManagerSPI", source = "payloadManagerSPI")
    @Mapping(target = "binaryData", source = "binaryData")
    @Mapping(target = "fileName", source = "fileName")
    @Mapping(target = "mime", source = "mime")
    @Mapping(target = "type", source = "type")
    @Mapping(target = "processingState", source = "processingState")
    @Mapping(target = "processingDetail", source = "processingDetail")
    void copyPayloadStorageFields(PartInfo sourcePartInfo, @MappingTarget PartInfo managedPartInfo);
}
