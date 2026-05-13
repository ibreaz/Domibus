package eu.domibus.core.payload.persistence;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.PartInfo;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class PayloadPersistenceHelperIT extends AbstractTomcatTestIT {

    @Autowired
    private PayloadPersistenceHelper payloadPersistenceHelper;

    @Test
    void validatePayloadSize_withExplicitLength_throwsWhenPayloadExceedsConfiguredMaxSize() {
        long payloadLength = 100000L;
        long payloadMaxSize = 40L;
        String payloadHref = "cid:payload";
        PartInfo partInfo = new PartInfo();
        partInfo.setHref(payloadHref);
        partInfo.setMaxSize(payloadMaxSize);
        partInfo.setLength(1L);

        InvalidPayloadSizeException exception = Assertions.assertThrows(InvalidPayloadSizeException.class,
                () -> payloadPersistenceHelper.validatePayloadSize(partInfo, payloadLength, false));

        Assertions.assertEquals("[DOM_007]:Payload size [" + payloadLength + " b] is greater than the maximum value defined ["
                        + payloadMaxSize + " kb] for payload [" + payloadHref + "]",
                exception.getMessage());
    }
}