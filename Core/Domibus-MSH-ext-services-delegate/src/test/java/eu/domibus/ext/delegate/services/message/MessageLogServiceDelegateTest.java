package eu.domibus.ext.delegate.services.message;

import eu.domibus.api.message.MessageLogInfo;
import eu.domibus.api.message.MessagesLogService;
import eu.domibus.api.message.UserMessageSecurityService;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PayloadType;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.api.security.OutOfScopeMessageAccessException;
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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageLogServiceDelegateTest {

    private static final String ORIGINAL_USER = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1";
    private static final String OTHER_ORIGINAL_SENDER = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C3";
    private static final String OTHER_FINAL_RECIPIENT = "urn:oasis:names:tc:ebcore:partyid-type:unregistered:C2";

    @InjectMocks
    MessageLogServiceDelegate messageLogServiceDelegate;

    @Mock
    MessagesLogService messagesLogService;

    @Mock
    MessageLogExtMapper messageLogExtMapper;

    @Mock
    DateUtil dateUtil;

    @Mock
    AuthUtils authUtils;

    @Mock
    MessageRetrieverExtService messageRetrieverExtService;

    @Mock
    PartInfoService partInfoService;

    @Mock
    UserMessageSecurityService userMessageSecurityService;

    @BeforeEach
    void setupMocks() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void findMessages_roleUserWithoutFinalRecipient_addsRoleUserOwnershipFilter() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);
        when(messageLogExtMapper.createFilterMap(any(MessageLogFilterDTO.class), eq(dateUtil))).thenReturn(new HashMap<>());
        when(messagesLogService.findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), anyMap(), anyList(), nullable(String.class), nullable(Boolean.class)))
                .thenReturn(new ArrayList<>());

        messageLogServiceDelegate.findMessages(filter);

        ArgumentCaptor<Map<String, Object>> capturedFilters = ArgumentCaptor.forClass(Map.class);
        verify(messagesLogService).findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), capturedFilters.capture(), anyList(), nullable(String.class), nullable(Boolean.class));
        Assertions.assertEquals(ORIGINAL_USER, capturedFilters.getValue().get("roleUserOriginalUser"));
    }

    @Test
    void findMessages_roleUserWithDifferentFinalRecipient_keepsOwnershipFilter() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setFinalRecipient(OTHER_FINAL_RECIPIENT);
        HashMap<String, Object> filterMap = new HashMap<>();
        filterMap.put("finalRecipient", OTHER_FINAL_RECIPIENT);

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);
        when(messageLogExtMapper.createFilterMap(any(MessageLogFilterDTO.class), eq(dateUtil))).thenReturn(filterMap);
        when(messagesLogService.findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), anyMap(), anyList(), nullable(String.class), nullable(Boolean.class)))
                .thenReturn(new ArrayList<>());

        messageLogServiceDelegate.findMessages(filter);

        ArgumentCaptor<Map<String, Object>> capturedFilters = ArgumentCaptor.forClass(Map.class);
        verify(messagesLogService).findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), capturedFilters.capture(), anyList(), nullable(String.class), nullable(Boolean.class));
        Assertions.assertEquals(ORIGINAL_USER, capturedFilters.getValue().get("roleUserOriginalUser"));
        Assertions.assertEquals(OTHER_FINAL_RECIPIENT, capturedFilters.getValue().get("finalRecipient"));
    }

    @Test
    void findMessages_roleUserWithDifferentOriginalSender_keepsOwnershipFilter() {
        MessageLogFilterDTO filter = new MessageLogFilterDTO();
        filter.setOriginalSender(OTHER_ORIGINAL_SENDER);
        HashMap<String, Object> filterMap = new HashMap<>();
        filterMap.put("originalSender", OTHER_ORIGINAL_SENDER);

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);
        when(messageLogExtMapper.createFilterMap(any(MessageLogFilterDTO.class), eq(dateUtil))).thenReturn(filterMap);
        when(messagesLogService.findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), anyMap(), anyList(), nullable(String.class), nullable(Boolean.class)))
                .thenReturn(new ArrayList<>());

        messageLogServiceDelegate.findMessages(filter);

        ArgumentCaptor<Map<String, Object>> capturedFilters = ArgumentCaptor.forClass(Map.class);
        verify(messagesLogService).findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), capturedFilters.capture(), anyList(), nullable(String.class), nullable(Boolean.class));
        Assertions.assertEquals(ORIGINAL_USER, capturedFilters.getValue().get("roleUserOriginalUser"));
        Assertions.assertEquals(OTHER_ORIGINAL_SENDER, capturedFilters.getValue().get("originalSender"));
    }

    @Test
    void getMessage_roleUserWithDifferentFinalRecipient_throwsAuthenticationException() {
        Long entityId = 101L;
        MessageLogInfo messageLogInfo = new MessageLogInfo();

        MessageLogDTO messageLogDTO = new MessageLogDTO();
        messageLogDTO.setFinalRecipient(OTHER_FINAL_RECIPIENT);

        when(messagesLogService.getMessageByEntityId(entityId, null)).thenReturn(messageLogInfo);
        when(messageLogExtMapper.toMessageLogDTO(messageLogInfo)).thenReturn(messageLogDTO);
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);
        doThrow(new OutOfScopeMessageAccessException("denied")).when(userMessageSecurityService)
            .checkMessageAuthorizationWithUnsecureLoginAllowed(entityId);

        Assertions.assertThrows(AuthenticationExtException.class, () -> messageLogServiceDelegate.getMessage(entityId, null));
    }

    @Test
    void getMessage_roleUserWithMatchingOriginalSender_allowsAccess() throws Exception {
        Long entityId = 102L;
        MessageLogInfo messageLogInfo = new MessageLogInfo();

        MessageLogDTO messageLogDTO = new MessageLogDTO();
        messageLogDTO.setOriginalSender(ORIGINAL_USER);
        messageLogDTO.setFinalRecipient(OTHER_FINAL_RECIPIENT);

        when(messagesLogService.getMessageByEntityId(entityId, null)).thenReturn(messageLogInfo);
        when(messageLogExtMapper.toMessageLogDTO(messageLogInfo)).thenReturn(messageLogDTO);
        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(ORIGINAL_USER);

        MessageLogDTO result = messageLogServiceDelegate.getMessage(entityId, null);

        Assertions.assertSame(messageLogDTO, result);
        verify(userMessageSecurityService).checkMessageAuthorizationWithUnsecureLoginAllowed(entityId);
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

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(null);
        when(messageLogExtMapper.createFilterMap(any(MessageLogFilterDTO.class), eq(dateUtil))).thenReturn(new HashMap<>());
        when(messagesLogService.findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), anyMap(), anyList(), nullable(String.class), nullable(Boolean.class)))
            .thenReturn(Collections.singletonList(messageLogInfo));
        when(messageLogExtMapper.toMessageLogDTO(messageLogInfo)).thenReturn(dto);
        when(partInfoService.findPartInfoForMessages(Collections.singletonList(1001L))).thenReturn(partInfosByMessage);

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

        when(authUtils.getOriginalUserOrNullIfAdmin()).thenReturn(null);
        when(messageLogExtMapper.createFilterMap(any(MessageLogFilterDTO.class), eq(dateUtil))).thenReturn(new HashMap<>());
        when(messagesLogService.findMessages(any(eu.domibus.api.model.MessageType.class), nullable(Long.class), anyInt(), anyMap(), anyList(), nullable(String.class), nullable(Boolean.class)))
            .thenReturn(Collections.singletonList(messageLogInfo));
        when(messageLogExtMapper.toMessageLogDTO(messageLogInfo)).thenReturn(dto);
        when(partInfoService.findPartInfoForMessages(Collections.singletonList(1002L))).thenReturn(partInfosByMessage);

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
