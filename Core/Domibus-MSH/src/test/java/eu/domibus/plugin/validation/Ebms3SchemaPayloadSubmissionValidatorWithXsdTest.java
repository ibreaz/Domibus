package eu.domibus.plugin.validation;

import eu.domibus.plugin.Submission;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.ClassPathResource;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;

/**
 * Created by baciuco on 08/08/2016.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-14836 replace JMockit with another framework")
public class Ebms3SchemaPayloadSubmissionValidatorWithXsdTest {

    SchemaPayloadSubmissionValidator schemaPayloadSubmissionValidator;

    @BeforeEach
    public void init() throws JAXBException {
        JAXBContext jaxbContext = JAXBContext.newInstance("eu.domibus.core.plugin.validation");
        schemaPayloadSubmissionValidator = new SchemaPayloadSubmissionValidator();
        schemaPayloadSubmissionValidator.setJaxbContext(jaxbContext);
        schemaPayloadSubmissionValidator.setSchema(new ClassPathResource("eu/domibus/core/plugin/validation/payload.xsd"));
    }

    @Test
    public void testValidatePayloadWithValidPayload(@Mock final Submission.Payload payload) throws Exception {

        schemaPayloadSubmissionValidator.validatePayload(payload);
    }

    @Test
    void testValidatePayloadWithValidInvalidPayload(@Mock final Submission.Payload payload) throws Exception {

        Assertions.assertThrows(SubmissionValidationException. class, () -> schemaPayloadSubmissionValidator.validatePayload(payload));
    }
}
