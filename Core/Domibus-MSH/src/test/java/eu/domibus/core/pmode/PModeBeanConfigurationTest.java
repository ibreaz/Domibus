package eu.domibus.core.pmode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;

/**
 * @author Cosmin Baciu
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PModeBeanConfigurationTest {

    @InjectMocks
    PModeBeanConfiguration pModeBeanConfiguration;

    @Mock
    JAXBContext jaxbContext;

    @Test
    public void jaxbContextConfig() throws JAXBException {

        pModeBeanConfiguration.jaxbContextConfig();
        JAXBContext.newInstance(PModeBeanConfiguration.COMMON_MODEL_CONFIGURATION_JAXB_CONTEXT_PATH);
    }
}
