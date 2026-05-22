package eu.domibus.core.message.reliability;

import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.message.nonrepudiation.NonRepudiationConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPHeader;
import jakarta.xml.soap.SOAPMessage;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;


/**
 * @author Joze Rihtarsic
 * @since 4.2
 */
@SuppressWarnings({"UnusedAssignment", "ResultOfMethodCallIgnored"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ReliabilityCheckerTest {

    ReliabilityChecker testInstance = new ReliabilityChecker();

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptEmpty(@Mock SOAPMessage response,
            @Mock SOAPHeader header,
            @Mock NodeList nodelist) throws SOAPException {
        String messageId = "TestMessageId";
        when(response.getSOAPHeader()).thenReturn(header);
        when(header.getElementsByTagNameNS(NonRepudiationConstants.NS_NRR, NonRepudiationConstants.NRR_LN)).thenReturn(nodelist);
        when(nodelist.getLength()).thenReturn(0);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, messageId));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: No element found"));

    }

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptNull(@Mock SOAPMessage response,
            @Mock SOAPHeader header,
            @Mock NodeList nodelist) throws SOAPException {
        String messageId = "TestMessageId";
        when(response.getSOAPHeader()).thenReturn(header);
        when(header.getElementsByTagNameNS(NonRepudiationConstants.NS_NRR, NonRepudiationConstants.NRR_LN)).thenReturn(nodelist);
        when(nodelist.getLength()).thenReturn(1);
        when(nodelist.item(0)).thenReturn(null);

        EbMS3Exception ebMS3Exception = Assertions.assertThrows(EbMS3Exception.class, () -> testInstance.getNonRepudiationDetailsNodeFromReceipt(response, messageId));
        assertThat(ebMS3Exception.getMessage(), containsString("Invalid NonRepudiationInformation: No element found"));

    }

    @Test
    public void getNonRepudiationDetailsNodeFromReceiptExists(@Mock SOAPMessage response,
            @Mock SOAPHeader header,
            @Mock NodeList nodelist,
            @Mock Node node) throws SOAPException, EbMS3Exception {

        String messageId = "TestMessageId";

        when(response.getSOAPHeader()).thenReturn(header);

        when(header.getElementsByTagNameNS(NonRepudiationConstants.NS_NRR, NonRepudiationConstants.NRR_LN)).thenReturn(nodelist);

        when(nodelist.getLength()).thenReturn(1);

        when(nodelist.item(0)).thenReturn(node);
        Node result = testInstance.getNonRepudiationDetailsNodeFromReceipt(response, messageId);
        assertEquals(node, result);
    }
}
