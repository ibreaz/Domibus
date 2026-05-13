package eu.domibus.core.message.mapper;

import eu.domibus.api.model.PartInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

class PartInfoStorageFieldsMapperTest {

    private final PartInfoStorageFieldsMapper mapper = Mappers.getMapper(PartInfoStorageFieldsMapper.class);

    @Test
    void copyPayloadStorageFields_copiesCompressedFlag() {
        PartInfo sourcePartInfo = new PartInfo();
        sourcePartInfo.setCompressed(true);
        sourcePartInfo.setEncrypted(true);
        sourcePartInfo.setLength(123L);
        sourcePartInfo.setMime("text/xml");
        sourcePartInfo.setFileName("/tmp/payload.gz");
        sourcePartInfo.setPayloadManagerSPI("fs");

        PartInfo managedPartInfo = new PartInfo();
        managedPartInfo.setCompressed(false);
        managedPartInfo.setEncrypted(false);

        mapper.copyPayloadStorageFields(sourcePartInfo, managedPartInfo);

        Assertions.assertTrue(managedPartInfo.getCompressed());
        Assertions.assertTrue(managedPartInfo.getEncrypted());
        Assertions.assertEquals(123L, managedPartInfo.getLength());
        Assertions.assertEquals("text/xml", managedPartInfo.getMime());
        Assertions.assertEquals("/tmp/payload.gz", managedPartInfo.getFileName());
        Assertions.assertEquals("fs", managedPartInfo.getPayloadManagerSPI());
    }
}