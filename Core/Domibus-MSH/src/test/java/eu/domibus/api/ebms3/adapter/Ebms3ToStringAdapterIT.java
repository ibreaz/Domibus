package eu.domibus.api.ebms3.adapter;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.support.AnnotationConfigContextLoader;
import org.w3c.dom.Node;

import javax.xml.transform.TransformerException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Integration test for {@link ToStringAdapter}. The adapter relies on the static
 * {@code XMLFactoryProvider}, which resolves the {@link XMLUtil} bean through
 * {@link SpringContextProvider#getApplicationContext()}; a real Spring context wiring
 * both beans is therefore required (this is why the original mock-based unit test was disabled).
 *
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(loader = AnnotationConfigContextLoader.class)
public class Ebms3ToStringAdapterIT {

    @Configuration
    static class ContextConfiguration {

        @Bean
        public SpringContextProvider springContextProvider() {
            return new SpringContextProvider();
        }

        @Bean(XMLUtil.BEAN_NAME)
        public XMLUtil xmlUtil() {
            return new XMLUtilImpl(null);
        }

        @Bean
        public ToStringAdapter toStringAdapter() {
            return new ToStringAdapter();
        }
    }

    @Autowired
    ToStringAdapter toStringAdapter;

    @Test
    public void testToStringToNode() throws IOException, TransformerException {
        final String receiptPath = "dataset/as4/MSHAS4Response.xml";
        String receipt = IOUtils.toString(new ClassPathResource(receiptPath).getInputStream(), StandardCharsets.UTF_8);

        Node node = toStringAdapter.stringToNode(receipt);
        Node resultNode = toStringAdapter.stringToNode(toStringAdapter.nodeToString(node));
        assertEquals(node.getTextContent(), resultNode.getTextContent());
    }
}
