package eu.domibus.ext.delegate.services.error;

import com.google.common.primitives.Longs;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.UserMessageLog;
import eu.domibus.common.ErrorCode;
import eu.domibus.common.MessageDaoTestUtil;
import eu.domibus.core.error.ErrorLogDao;
import eu.domibus.core.error.ErrorLogEntry;
import eu.domibus.core.message.dictionary.MshRoleDao;
import eu.domibus.ext.domain.ErrorResultDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Integration test for {@link ErrorLogServiceDelegate}
 *
 * @author Ion Perpegel
 * @since 5.2.1
 */
public class ErrorLogServiceDelegateIT extends AbstractTomcatTestIT {

    @Autowired
    private ErrorLogServiceDelegate errorLogServiceDelegate;

    @Autowired
    private MessageDaoTestUtil messageDaoTestUtil;

    @Autowired
    private ErrorLogDao errorLogDao;

    @Autowired
    private MshRoleDao mshRoleDao;

    private UserMessageLog firstMessageLog;
    private UserMessageLog secondMessageLog;
    private final List<ErrorLogEntry> createdErrors = new ArrayList<>();

    @BeforeEach
    void setUp() {
        firstMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "ErrorLogServiceDelegateIT-1-" + UUID.randomUUID(), new Date());
        secondMessageLog = messageDaoTestUtil.createUserMessageAndUserMessageLog(
                "ErrorLogServiceDelegateIT-2-" + UUID.randomUUID(), new Date());

        createdErrors.add(createErrorLog(firstMessageLog.getUserMessage(), MSHRole.RECEIVING, ErrorCode.EBMS_0001, "error-1"));
        createdErrors.add(createErrorLog(firstMessageLog.getUserMessage(), MSHRole.RECEIVING, ErrorCode.EBMS_0002, "error-2"));
        createdErrors.add(createErrorLog(secondMessageLog.getUserMessage(), MSHRole.SENDING, ErrorCode.EBMS_0004, "error-3"));
    }

    @AfterEach
    void tearDown() {
        errorLogDao.deleteAll(createdErrors);
        messageDaoTestUtil.deleteMessages(Longs.asList(firstMessageLog.getEntityId(), secondMessageLog.getEntityId()));
    }

    @Test
    void testGetErrorsOfMessage() {
        List<ErrorResultDTO> errors = errorLogServiceDelegate.getErrorsOfMessage(firstMessageLog.getEntityId());

        Assertions.assertNotNull(errors);
        Assertions.assertEquals(2, errors.size());
        Assertions.assertTrue(errors.stream().allMatch(err -> err.getErrorCode() != null));
        Assertions.assertTrue(errors.stream().allMatch(err -> err.getErrorDetail() != null));
        Assertions.assertTrue(errors.stream().allMatch(err -> err.getEntityId() != null));
    }

    @Test
    void testGetErrorsForMessages() {
        Map<Long, List<ErrorResultDTO>> errorsMap = errorLogServiceDelegate.getErrorsForMessages(
                List.of(firstMessageLog.getEntityId(), secondMessageLog.getEntityId()));

        Assertions.assertNotNull(errorsMap);
        Assertions.assertEquals(2, errorsMap.size());
        Assertions.assertTrue(errorsMap.containsKey(firstMessageLog.getEntityId()));
        Assertions.assertTrue(errorsMap.containsKey(secondMessageLog.getEntityId()));
        Assertions.assertEquals(2, errorsMap.get(firstMessageLog.getEntityId()).size());
        Assertions.assertEquals(1, errorsMap.get(secondMessageLog.getEntityId()).size());
    }

    private ErrorLogEntry createErrorLog(UserMessage userMessage, MSHRole mshRole, ErrorCode errorCode, String detail) {
        ErrorLogEntry errorLogEntry = new ErrorLogEntry();
        errorLogEntry.setMshRole(mshRoleDao.findOrCreate(mshRole));
        errorLogEntry.setMessageInErrorId(userMessage.getMessageId());
        errorLogEntry.setErrorCode(errorCode.getErrorCodeName());
        errorLogEntry.setErrorDetail(detail);
        errorLogEntry.setTimestamp(new Date());
        errorLogEntry.setUserMessage(userMessage);
        errorLogDao.create(errorLogEntry);
        return errorLogEntry;
    }
}
