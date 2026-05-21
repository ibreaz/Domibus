package eu.domibus.api.ebms3.adapter;

import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.api.util.xml.XMLUtil;
import eu.domibus.core.util.xml.XMLUtilImpl;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.io.ClassPathResource;
import org.w3c.dom.Node;

import javax.xml.transform.TransformerException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author idragusa
 * @since 4.1
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class Ebms3ToStringAdapterTest {

    @InjectMocks
    ToStringAdapter toStringAdapter;

    @SuppressWarnings("unused")
    @Test
    @Disabled("EDELIVERY-16641")
    public void testToStringToNode(@Mock SpringContextProvider springContextProvider) throws IOException, TransformerException {
        SpringContextProvider.getApplicationContext().getBean(XMLUtil.BEAN_NAME, XMLUtil.class);

        final String receiptPath = "dataset/as4/MSHAS4Response.xml";
        String receipt = IOUtils.toString(new ClassPathResource(receiptPath).getInputStream(), StandardCharsets.UTF_8);

        Node node = toStringAdapter.stringToNode(receipt);
        Node resultNode = toStringAdapter.stringToNode(toStringAdapter.nodeToString(node));
        assertEquals(node.getTextContent(), resultNode.getTextContent());
    }
}
