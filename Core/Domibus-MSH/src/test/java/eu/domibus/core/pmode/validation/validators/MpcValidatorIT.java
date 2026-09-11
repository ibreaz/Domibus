package eu.domibus.core.pmode.validation.validators;

import eu.domibus.api.pmode.ValidationIssue;
import eu.domibus.common.model.configuration.Configuration;
import eu.domibus.core.pmode.PModeBeanConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Unmarshaller;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Integration Test for MpcValidator using real JAXB unmarshalling of PMode XML configurations.
 *
 * @author Ion Perpegel
 * @since 5.2
 */
public class MpcValidatorIT {

    private MpcValidator mpcValidator;
    private JAXBContext jaxbContext;

    @BeforeEach
    public void setUp() throws JAXBException {
        mpcValidator = new MpcValidator();
        jaxbContext = JAXBContext.newInstance(PModeBeanConfiguration.COMMON_MODEL_CONFIGURATION_JAXB_CONTEXT_PATH);
    }

    private Configuration unmarshalPMode(String xmlContent) throws Exception {
        Unmarshaller unmarshaller = jaxbContext.createUnmarshaller();
        Configuration config = (Configuration) unmarshaller.unmarshal(new ByteArrayInputStream(xmlContent.getBytes(StandardCharsets.UTF_8)));
        if (config.getMpcsXml() != null && config.getMpcsXml().getMpc() != null) {
            config.setMpcs(new java.util.HashSet<>(config.getMpcsXml().getMpc()));
        }
        return config;
    }

    @Test
    public void validate_whenRetentionSentConfiguredInXml_returnsWarning() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<db:configuration xmlns:db=\"http://domibus.eu/configuration\" party=\"blue_gw\">\n" +
                "    <mpcs>\n" +
                "        <mpc name=\"defaultMpc\"\n" +
                "             qualifiedName=\"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC\"\n" +
                "             enabled=\"true\" default=\"true\"\n" +
                "             retention_downloaded=\"14400\"\n" +
                "             retention_undownloaded=\"14400\"\n" +
                "             retention_sent=\"14400\"/>\n" +
                "    </mpcs>\n" +
                "    <businessProcesses/>\n" +
                "</db:configuration>";

        Configuration configuration = unmarshalPMode(xml);
        List<ValidationIssue> issues = mpcValidator.validate(configuration);

        Assertions.assertEquals(1, issues.size());
        Assertions.assertEquals(ValidationIssue.Level.WARNING, issues.get(0).getLevel());
        Assertions.assertTrue(issues.get(0).getMessage().contains("'retention_sent' is used for both success and failure cases"));
    }

    @Test
    public void validate_whenRetentionSentOmittedInXml_returnsNoWarning() throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<db:configuration xmlns:db=\"http://domibus.eu/configuration\" party=\"blue_gw\">\n" +
                "    <mpcs>\n" +
                "        <mpc name=\"defaultMpc\"\n" +
                "             qualifiedName=\"http://docs.oasis-open.org/ebxml-msg/ebms/v3.0/ns/core/200704/defaultMPC\"\n" +
                "             enabled=\"true\" default=\"true\"\n" +
                "             retention_downloaded=\"14400\"\n" +
                "             retention_undownloaded=\"14400\"/>\n" +
                "    </mpcs>\n" +
                "    <businessProcesses/>\n" +
                "</db:configuration>";

        Configuration configuration = unmarshalPMode(xml);
        List<ValidationIssue> issues = mpcValidator.validate(configuration);

        Assertions.assertTrue(issues.isEmpty(), "No warning should be issued when retention_sent is omitted from XML");
    }
}
