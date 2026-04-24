package eu.domibus.ext.delegate.mapper;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;

/**
 * Integration tests for {@link MessageLogExtMapper}.
 */
public class MessageLogExtMapperTestIT extends AbstractTomcatTestIT {

    @Autowired
    private MessageLogExtMapper messageLogExtMapper;

    @Test
    public void createFilterMap_withActionAndServiceFilters() {
        MessageLogFilterDTO filterDTO = new MessageLogFilterDTO();
        filterDTO.setAction("TC1Leg1");
        filterDTO.setServiceType("tc1");
        filterDTO.setServiceValue("bdx:noprocess");

        HashMap<String, Object> filters = messageLogExtMapper.createFilterMap(filterDTO, null);

        Assertions.assertNotNull(filters);
        Assertions.assertEquals("TC1Leg1", filters.get("action"));
        Assertions.assertEquals("tc1", filters.get("serviceType"));
        Assertions.assertEquals("bdx:noprocess", filters.get("serviceValue"));
    }
}
