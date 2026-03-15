package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.MessagesLogService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.util.DateUtil;
import eu.domibus.ext.delegate.mapper.MessageLogExtMapper;
import eu.domibus.ext.domain.AttachmentDTO;
import eu.domibus.ext.domain.AttachmentContentStatusDTO;
import eu.domibus.ext.domain.PayloadProcessingStateDTO;
import eu.domibus.ext.domain.PayloadTypeDTO;
import eu.domibus.ext.domain.messagelog.MessageLogDTO;
import eu.domibus.ext.domain.messagelog.MessageLogFilterDTO;
import eu.domibus.ext.exceptions.AuthenticationExtException;
import eu.domibus.ext.services.MessageRetrieverExtService;
import mockit.Expectations;
import mockit.Injectable;
import mockit.Tested;
import mockit.Verifications;
import mockit.integration.junit5.JMockitExtension;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@ExtendWith(JMockitExtension.class)
class MessageLogServiceDelegateTest {

    private static final String ORIGINAL_USER = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1";
    private static final String OTHER_FINAL_RECIPIENT = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C2";

    @Tested
    MessageLogServiceDelegate messageLogServiceDelegate;

    @Injectable
    MessagesLogService messagesLogService;

    @Injectable
    MessageLogExtMapper messageLogExtMapper;

    @Injectable
    DateUtil dateUtil;

    @Injectable
    AuthUtils authUtils;

    @Injectable
    MessageRetrieverExtService messageRetrieverExtService;

    @Injectable
    PartInfoService partInfoService;

    @Test
    void findMessages_roleUserWithoutFinalRecipient_forcesAuthenticatedOriginalUserInFilter() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();

        new Expectations() {{
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            authUtils.getOriginalUserOrNullIfAdmin();
            result = ORIGINAL_USER;

            messageLogExtMapper.createFilterMap((MessageLogFilterDTO) any, dateUtil);
            result = new HashMap<String, Object>();

            messagesLogService.findMessages((eu.domibus.api.model.MessageType) any, (Long) any, anyInt,
                    (java.util.Map<String, Object>) any, (List<String>) any, (String) any, (Boolean) any);
            result = new ArrayList<MessageLogInfo>();
        }};

        messageLogServiceDelegate.findMessages(filter);

        new Verifications() {{
            MessageLogFilterDTO capturedFilter;
            messageLogExtMapper.createFilterMap(capturedFilter = withCapture(), dateUtil);
            Assertions.assertEquals(ORIGINAL_USER, capturedFilter.getFinalRecipient());
        }};
    }

    @Test
    void findMessages_roleUserWithDifferentFinalRecipient_throwsAuthenticationException() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setFinalRecipient(OTHER_FINAL_RECIPIENT);

        new Expectations() {{
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            authUtils.getOriginalUserOrNullIfAdmin();
            result = ORIGINAL_USER;
        }};

        Assertions.assertThrows(AuthenticationExtException.class, () -> messageLogServiceDelegate.findMessages(filter));

        new Verifications() {{
            messagesLogService.findMessages((eu.domibus.api.model.MessageType) any, (Long) any, anyInt,
                    (java.util.Map<String, Object>) any, (List<String>) any, (String) any, (Boolean) any);
            times = 0;
        }};
    }

    @Test
    void getMessage_roleUserWithDifferentFinalRecipient_throwsAuthenticationException() {
        Long entityId = 101L;
        MessageLogInfo messageLogInfo = new MessageLogInfo();

        MessageLogDTO messageLogDTO = new MessageLogDTO();
        messageLogDTO.setFinalRecipient(OTHER_FINAL_RECIPIENT);

        new Expectations() {{
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            messagesLogService.getMessageByEntityId(entityId, null);
            result = messageLogInfo;

            messageLogExtMapper.toMessageLogDTO(messageLogInfo);
            result = messageLogDTO;

            authUtils.getOriginalUserOrNullIfAdmin();
            result = ORIGINAL_USER;
        }};

        Assertions.assertThrows(AuthenticationExtException.class, () -> messageLogServiceDelegate.getMessage(entityId, null));
    }

    @Test
    void findMessages_payloadInfo_mapsPayloadFieldsAndLegacyStatusFromCorePartInfo() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setFields(Collections.singletonList("payload_info"));

        MessageLogInfo messageLogInfo = new MessageLogInfo();
        MessageLogDTO dto = new MessageLogDTO();
        dto.setEntityId(1001L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:test-1");
        partInfo.setMime("application/octet-stream");
        partInfo.setInBody(false);
        partInfo.setType(PayloadType.MANUAL_UPLOAD);
        partInfo.setProcessingState(PayloadProcessingState.FAILED);
        partInfo.setProcessingDetail("Manual upload failed");

        Map<Long, List<PartInfo>> partInfosByMessage = new HashMap<>();
        partInfosByMessage.put(1001L, Collections.singletonList(partInfo));

        new Expectations() {{
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            authUtils.getOriginalUserOrNullIfAdmin();
            result = null;

            messageLogExtMapper.createFilterMap((MessageLogFilterDTO) any, dateUtil);
            result = new HashMap<String, Object>();

            messagesLogService.findMessages((eu.domibus.api.model.MessageType) any, (Long) any, anyInt,
                    (java.util.Map<String, Object>) any, (List<String>) any, (String) any, (Boolean) any);
            result = Collections.singletonList(messageLogInfo);

            messageLogExtMapper.toMessageLogDTO(messageLogInfo);
            result = dto;

            partInfoService.findPartInfoForMessages(Collections.singletonList(1001L));
            result = partInfosByMessage;
        }};

        var result = messageLogServiceDelegate.findMessages(filter);

        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertEquals(1, result.getMessageLogEntries().size());
        Assertions.assertNotNull(result.getMessageLogEntries().get(0).getAttachments());
        Assertions.assertEquals(1, result.getMessageLogEntries().get(0).getAttachments().size());

        AttachmentDTO attachment = result.getMessageLogEntries().get(0).getAttachments().get(0);
        Assertions.assertEquals(PayloadTypeDTO.MANUAL_UPLOAD, attachment.getType());
        Assertions.assertEquals(PayloadProcessingStateDTO.FAILED, attachment.getProcessingState());
        Assertions.assertEquals("Manual upload failed", attachment.getProcessingDetail());
        Assertions.assertEquals(AttachmentContentStatusDTO.UPLOAD_FAILED, attachment.getContentStatus());
    }

    @Test
    void findMessages_payloadInfo_keepsLegacyStatusNullWhenLifecycleMetadataMissing() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setFields(Collections.singletonList("payload_info"));

        MessageLogInfo messageLogInfo = new MessageLogInfo();
        MessageLogDTO dto = new MessageLogDTO();
        dto.setEntityId(1002L);

        PartInfo partInfo = new PartInfo();
        partInfo.setHref("cid:test-2");
        partInfo.setMime("application/octet-stream");
        partInfo.setInBody(false);
        partInfo.setType(null);
        partInfo.setProcessingState(null);

        Map<Long, List<PartInfo>> partInfosByMessage = new HashMap<>();
        partInfosByMessage.put(1002L, Collections.singletonList(partInfo));

        new Expectations() {{
            authUtils.checkHasAdminRoleOrUserRoleWithOriginalUser();
            authUtils.getOriginalUserOrNullIfAdmin();
            result = null;

            messageLogExtMapper.createFilterMap((MessageLogFilterDTO) any, dateUtil);
            result = new HashMap<String, Object>();

            messagesLogService.findMessages((eu.domibus.api.model.MessageType) any, (Long) any, anyInt,
                    (java.util.Map<String, Object>) any, (List<String>) any, (String) any, (Boolean) any);
            result = Collections.singletonList(messageLogInfo);

            messageLogExtMapper.toMessageLogDTO(messageLogInfo);
            result = dto;

            partInfoService.findPartInfoForMessages(Collections.singletonList(1002L));
            result = partInfosByMessage;
        }};

        var result = messageLogServiceDelegate.findMessages(filter);

        Assertions.assertNotNull(result);
        Assertions.assertNotNull(result.getMessageLogEntries());
        Assertions.assertEquals(1, result.getMessageLogEntries().size());
        Assertions.assertNotNull(result.getMessageLogEntries().get(0).getAttachments());
        Assertions.assertEquals(1, result.getMessageLogEntries().get(0).getAttachments().size());

        AttachmentDTO attachment = result.getMessageLogEntries().get(0).getAttachments().get(0);
        Assertions.assertNull(attachment.getContentStatus());
    }
}
