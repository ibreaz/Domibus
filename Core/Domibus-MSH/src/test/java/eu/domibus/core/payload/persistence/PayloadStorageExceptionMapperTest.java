package eu.domibus.core.payload.persistence;

import eu.domibus.api.model.PartInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadStorageExceptionMapperTest {

    private final PayloadStorageExceptionMapper mapper = new PayloadStorageExceptionMapper();

    @Test
    void map_convertsMysqlPacketLimitToInvalidPayloadSizeException() {
        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:message");
        partInfo.setLength(49470540L);

        RuntimeException source = new RuntimeException(
                "could not execute batch [Packet for query is too large (49,470,540 > 12,582,912). You can change this value on the server by setting the 'max_allowed_packet' variable.]"
        );

        RuntimeException mapped = mapper.map(partInfo, source);

        assertTrue(mapped instanceof InvalidPayloadSizeException);
        assertEquals(
                "[DOM_007]:Payload size [48312 kb] is greater than the maximum technical limit [12288 kb] for payload [cid:message]",
                mapped.getMessage()
        );
    }

    @Test
    void map_returnsOriginalExceptionWhenPacketLimitIsNotPresent() {
        RuntimeException source = new RuntimeException("other failure");

        RuntimeException mapped = mapper.map(null, source);

        assertSame(source, mapped);
    }
}