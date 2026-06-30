package eu.domibus.ext.delegate.mapper;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.*;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.party.Party;
import eu.domibus.api.process.Process;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.ext.domain.*;
import eu.europa.ec.digit.commons.test.api.ObjectService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;

/**
 * @author François Gautier
 * @since 5.0
 */
@Transactional
public class DomibusExtMapperTestIT extends AbstractTomcatTestIT {

    @Autowired
    private DomibusExtMapper domibusExtMapper;

    @Autowired
    private ObjectService objectService;

    @Test
    public void DomainToDomainDTO() {
        DomainDTO toConvert = (DomainDTO) objectService.createInstance(DomainDTO.class);
        final Domain converted = domibusExtMapper.domainDTOToDomain(toConvert);
        final DomainDTO convertedBack = domibusExtMapper.domainToDomainDTO(converted);

        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void JmsMessageToJmsMessageDTO() {
        JmsMessageDTO toConvert = (JmsMessageDTO) objectService.createInstance(JmsMessageDTO.class);
        final JmsMessage converted = domibusExtMapper.jmsMessageDTOToJmsMessage(toConvert);
        final JmsMessageDTO convertedBack = domibusExtMapper.jmsMessageToJmsMessageDTO(converted);

        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void UserMessageToUserMessageDTO() {
        UserMessage userMessage = new UserMessage();
        userMessage.setMessageId("messageId");
        userMessage.setRefToMessageId("refToMessageId");
        userMessage.setConversationId("conversationId");
        Date timestamp = new Date();
        userMessage.setTimestamp(timestamp);

        MSHRoleEntity mshRole = new MSHRoleEntity();
        mshRole.setRole(MSHRole.RECEIVING);
        userMessage.setMshRole(mshRole);

        ActionEntity action = new ActionEntity();
        action.setValue("action");
        userMessage.setAction(action);

        ServiceEntity service = new ServiceEntity();
        service.setValue("serviceValue");
        service.setType("serviceType");
        userMessage.setService(service);

        AgreementRefEntity agreementRef = new AgreementRefEntity();
        agreementRef.setValue("agreementValue");
        agreementRef.setType("agreementType");
        userMessage.setAgreementRef(agreementRef);

        MpcEntity mpc = new MpcEntity();
        mpc.setValue("mpcValue");
        userMessage.setMpc(mpc);

        PartyId fromParty = new PartyId();
        fromParty.setValue("fromValue");
        fromParty.setType("fromType");
        PartyRole fromRole = new PartyRole();
        fromRole.setValue("fromRole");
        From from = new From();
        from.setFromPartyId(fromParty);
        from.setFromRole(fromRole);

        PartyId toParty = new PartyId();
        toParty.setValue("toValue");
        toParty.setType("toType");
        PartyRole toRole = new PartyRole();
        toRole.setValue("toRole");
        To to = new To();
        to.setToPartyId(toParty);
        to.setToRole(toRole);

        PartyInfo partyInfo = new PartyInfo();
        partyInfo.setFrom(from);
        partyInfo.setTo(to);
        userMessage.setPartyInfo(partyInfo);

        MessageProperty messageProperty = new MessageProperty();
        messageProperty.setName("propName");
        messageProperty.setValue("propValue");
        messageProperty.setType("propType");
        userMessage.setMessageProperties(new HashSet<>(Collections.singletonList(messageProperty)));

        final UserMessageDTO dto = domibusExtMapper.userMessageToUserMessageDTO(userMessage);

        Assertions.assertEquals("messageId", dto.getMessageInfo().getMessageId());
        Assertions.assertEquals("refToMessageId", dto.getMessageInfo().getRefToMessageId());
        Assertions.assertEquals(timestamp, dto.getMessageInfo().getTimestamp());
        Assertions.assertEquals(MSHRoleDTO.RECEIVING, dto.getMshRole());
        Assertions.assertEquals("conversationId", dto.getCollaborationInfo().getConversationId());
        Assertions.assertEquals("action", dto.getCollaborationInfo().getAction());
        Assertions.assertEquals("serviceValue", dto.getCollaborationInfo().getService().getValue());
        Assertions.assertEquals("serviceType", dto.getCollaborationInfo().getService().getType());
        Assertions.assertEquals("agreementValue", dto.getCollaborationInfo().getAgreementRef().getValue());
        Assertions.assertEquals("agreementType", dto.getCollaborationInfo().getAgreementRef().getType());
        Assertions.assertEquals("mpcValue", dto.getMpc());
        Assertions.assertEquals("fromRole", dto.getPartyInfo().getFrom().getRole());
        Assertions.assertEquals("fromValue", dto.getPartyInfo().getFrom().getPartyId().iterator().next().getValue());
        Assertions.assertEquals("toRole", dto.getPartyInfo().getTo().getRole());
        Assertions.assertEquals("toValue", dto.getPartyInfo().getTo().getPartyId().iterator().next().getValue());
        Assertions.assertEquals("propValue", dto.getMessageProperties().getProperty().iterator().next().getValue());
        Assertions.assertNull(dto.getPayloadInfo());
    }

    @Test
    public void PartyToPartyDTO() {
        PartyDTO toConvert = (PartyDTO) objectService.createInstance(PartyDTO.class);
        final Party converted = domibusExtMapper.partyDTOToParty(toConvert);
        final PartyDTO convertedBack = domibusExtMapper.partyToPartyDTO(converted);
        // these fields are missing in PartyDTO, fill them so the assertion works
        convertedBack.setCertificateContent(toConvert.getCertificateContent());
        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void TrustStoreToTrustStoreDTO() {
        TrustStoreDTO toConvert = (TrustStoreDTO) objectService.createInstance(TrustStoreDTO.class);
        final TrustStoreEntry converted = domibusExtMapper.trustStoreDTOToTrustStoreEntry(toConvert);
        final TrustStoreDTO convertedBack = domibusExtMapper.trustStoreEntryToTrustStoreDTO(converted);

        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void partiesToPartiesDTO() {
        PartyDTO toConvert = (PartyDTO) objectService.createInstance(PartyDTO.class);
        final Party converted = domibusExtMapper.partyDTOToParty(toConvert);
        final List<PartyDTO> convertedBack = domibusExtMapper.partiesToPartiesDTO(Collections.singletonList(converted));
        // these fields are missing in PartyDTO, fill them so the assertion works
        convertedBack.get(0).setCertificateContent(toConvert.getCertificateContent());
        objectService.assertObjects(convertedBack.get(0), toConvert);
    }

    @Test
    public void processListToProcessesDTO() {
        ProcessDTO toConvert = (ProcessDTO) objectService.createInstance(ProcessDTO.class);
        final Process converted = domibusExtMapper.processDTOToProcess(toConvert);
        final List<ProcessDTO> convertedBack = domibusExtMapper.processListToProcessesDTO(Collections.singletonList(converted));

        objectService.assertObjects(convertedBack.get(0), toConvert);
    }

    @Test
    public void securityProfileApiToDTO() {
        SecurityProfileDTO toConvert = (SecurityProfileDTO) objectService.createInstance(SecurityProfileDTO.class);
        final SecurityProfile converted = domibusExtMapper.securityProfileDTOToApi(toConvert);
        final SecurityProfileDTO convertedBack = domibusExtMapper.securityProfileApiToDTO(converted);
        objectService.assertObjects(convertedBack, toConvert);
    }

    @Test
    public void certificatePurposeApiToDTO() {
        CertificatePurposeDTO toConvert = (CertificatePurposeDTO) objectService.createInstance(CertificatePurposeDTO.class);
        final CertificatePurpose converted = domibusExtMapper.certificatePurposeDTOToApi(toConvert);
        final CertificatePurposeDTO convertedBack = domibusExtMapper.certificatePurposeApiToDTO(converted);
        objectService.assertObjects(convertedBack, toConvert);
    }
}
