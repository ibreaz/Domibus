package eu.domibus.core.message.plugin.handler;

import eu.domibus.AbstractIT;
import eu.domibus.api.model.MessageType;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.api.plugin.BackendConnectorService;
import eu.domibus.core.message.MessagesLogServiceImpl;
import eu.domibus.core.message.PartInfoDao;
import eu.domibus.core.message.UserMessageLogDao;
import eu.domibus.core.plugin.BackendConnectorProvider;
import eu.domibus.core.plugin.handler.DatabaseMessageHandler;
import eu.domibus.messaging.MessagingProcessingException;
import eu.domibus.plugin.BackendConnector;
import eu.domibus.plugin.Submission;
import eu.domibus.test.common.SubmissionUtil;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.*;

import static eu.domibus.api.ebms3.model.Ebms3Property.MIME_TYPE;
import static eu.domibus.messaging.MessageConstants.COMPRESSION_PROPERTY_KEY;
import static org.junit.Assert.assertNotNull;

@Transactional
public class DatabaseMessageHandlerTestIT extends AbstractIT {

    @Configuration
    static class ContextConfiguration {
        @Primary
        @Bean
        public BackendConnectorService backendConnectorProvider() {
            return Mockito.mock(BackendConnectorService.class);
        }
    }

    @Autowired
    protected SubmissionUtil submissionUtil;

    @Autowired
    BackendConnectorProvider backendConnectorProvider;

    @Autowired
    DatabaseMessageHandler databaseMessageHandler;

    @Autowired
    MessagesLogServiceImpl messagesLogService;

    @Autowired
    UserMessageLogDao userMessageLogDao;

    @Before
    public void before() {
        BackendConnector backendConnector = Mockito.mock(BackendConnector.class);
        Mockito.when(backendConnectorProvider.getBackendConnector(Mockito.any(String.class))).thenReturn(backendConnector);
    }

    @Test
    public void submit() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        uploadPmode();
        final String messageId = databaseMessageHandler.submit(submission, "mybackend");

        final UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId);
        assertNotNull(userMessageLog);

        final HashMap<String, Object> filters = new HashMap<>();
        filters.put("receivedTo", new Date());
        messagesLogService.countAndFindPaged(MessageType.USER_MESSAGE, 0, 10, "received", false, filters, Collections.emptyList());
    }

    @Test
    public void submitWithNoFromPartyId() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.getFromParties().clear();

        uploadPmode();
        try {
            databaseMessageHandler.submit(submission, "mybackend");
            Assert.fail("Messaging exception should have been thrown");
        } catch (Exception e) {
            Assert.assertTrue(e instanceof MessagingProcessingException);
            Assert.assertTrue(e.getMessage().contains("Mandatory field From PartyId is not provided"));
        }
    }

    @Test
    public void submitWithNoToPartyId() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        submission.getToParties().clear();

        uploadPmode();
        try {
            databaseMessageHandler.submit(submission, "mybackend");
            Assert.fail("Messaging exception should have been thrown");
        } catch (Exception e) {
            Assert.assertTrue(e instanceof MessagingProcessingException);
            Assert.assertTrue(e.getMessage().contains("ValueInconsistent detail: Mandatory field To PartyId is not provided"));
        }
    }

    @Autowired
    PartInfoDao partInfoDao;

    @Test
    public void testPartInfo() throws MessagingProcessingException, IOException {
        Submission submission = submissionUtil.createSubmission();
        uploadPmode();
        final String messageId = databaseMessageHandler.submit(submission, "mybackend");

        final UserMessageLog userMessageLog = userMessageLogDao.findByMessageId(messageId);
        assertNotNull(userMessageLog);

        List<PartInfo> partInfos = partInfoDao.findPartInfoByUserMessageEntityId(userMessageLog.getEntityId());
        Assert.assertEquals(1, partInfos.size());
        Set<PartProperty> partProperties = partInfos.get(0).getPartProperties();
        Assert.assertEquals(2, partProperties.size());
        List<PartProperty> partPropertiesList = new ArrayList<>(partProperties);
        Assert.assertEquals(true, partPropertiesList.get(0).getName().equals(MIME_TYPE));
        Assert.assertEquals(true, partPropertiesList.get(1).getName().equals(COMPRESSION_PROPERTY_KEY));
    }
}
