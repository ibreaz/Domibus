package eu.domibus.ext.delegate.mapper;

import eu.domibus.api.diagnostics.AlertsCounts;
import eu.domibus.api.diagnostics.JmsQueuesInfo;
import eu.domibus.api.diagnostics.MessagesByStatusCounts;
import eu.domibus.api.diagnostics.VersionInfo;
import eu.domibus.api.jms.JmsMessage;
import eu.domibus.api.model.ActionEntity;
import eu.domibus.api.model.MessageProperty;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.PartyId;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.party.Party;
import eu.domibus.api.pki.KeyStoreContentInfo;
import eu.domibus.api.process.Process;
import eu.domibus.api.security.CertificatePurpose;
import eu.domibus.api.security.SecurityProfile;
import eu.domibus.api.security.SecurityProfileConfiguration;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.api.user.plugin.AuthenticationEntity;
import eu.domibus.ext.domain.*;
import eu.domibus.ext.domain.diagnostics.AlertsCountsDTO;
import eu.domibus.ext.domain.diagnostics.JmsQueuesInfoDTO;
import eu.domibus.ext.domain.diagnostics.MessagesByStatusCountsDTO;
import eu.domibus.ext.domain.diagnostics.VersionInfoDTO;
import org.mapstruct.DecoratedWith;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author Ioana Dragusanu (idragusa), azhikso
 * @since 4.1
 */
@Mapper(componentModel = "spring")
@DecoratedWith(DomibusExtMapperDecorator.class)
public interface DomibusExtMapper {

    Domain domainDTOToDomain(DomainDTO domain);

    DomainDTO domainToDomainDTO(Domain domain);

    @Mapping(target = "properties", ignore = true)
    JmsMessage jmsMessageDTOToJmsMessage(JmsMessageDTO jmsMessageDTO);

    @Mapping(target = "properties", ignore = true)
    JmsMessageDTO jmsMessageToJmsMessageDTO(JmsMessage jmsMessage);

    SecurityProfileConfigurationDTO securityProfileConfigurationDTO(SecurityProfileConfiguration securityProfileConfiguration);

    /**
     * Maps the {@link UserMessage} entity to a {@link UserMessageDTO}. The payload information is not populated by this
     * method (the entity does not carry the payload content): callers that need it (e.g. validation) set the
     * {@link PayloadInfoDTO} separately from the message's {@link PartInfo} list.
     */
    @Mapping(target = "mshRole", source = "mshRole.role")
    @Mapping(target = "messageInfo.messageId", source = "messageId")
    @Mapping(target = "messageInfo.refToMessageId", source = "refToMessageId")
    @Mapping(target = "messageInfo.timestamp", source = "timestamp")
    @Mapping(target = "collaborationInfo.conversationId", source = "conversationId")
    @Mapping(target = "collaborationInfo.action", source = "action")
    @Mapping(target = "collaborationInfo.service", source = "service")
    @Mapping(target = "collaborationInfo.agreementRef", source = "agreementRef")
    @Mapping(target = "collaborationInfo.agreementRef.pmode", ignore = true)
    @Mapping(target = "partyInfo.from.partyId", source = "partyInfo.from.fromPartyId")
    @Mapping(target = "partyInfo.from.role", source = "partyInfo.from.fromRole.value")
    @Mapping(target = "partyInfo.to.partyId", source = "partyInfo.to.toPartyId")
    @Mapping(target = "partyInfo.to.role", source = "partyInfo.to.toRole.value")
    @Mapping(target = "messageProperties.property", source = "messageProperties")
    @Mapping(target = "mpc", source = "mpc.value")
    @Mapping(target = "payloadInfo", ignore = true)
    UserMessageDTO userMessageToUserMessageDTO(UserMessage userMessage);

    default String actionEntityToActionValue(ActionEntity action) {
        return action == null ? null : action.getValue();
    }

    default Set<PartyIdDTO> partyIdToPartyIdDTOSet(PartyId partyId) {
        if (partyId == null) {
            return null;
        }
        Set<PartyIdDTO> result = new HashSet<>();
        PartyIdDTO partyIdDTO = new PartyIdDTO();
        partyIdDTO.setValue(partyId.getValue());
        partyIdDTO.setType(partyId.getType());
        result.add(partyIdDTO);
        return result;
    }

    PropertyDTO messagePropertyToPropertyDTO(MessageProperty messageProperty);

    Party partyDTOToParty(PartyDTO partyDTO);

    @Mapping(target = "certificateContent", ignore = true)
    PartyDTO partyToPartyDTO(Party party);

    TrustStoreEntry trustStoreDTOToTrustStoreEntry(TrustStoreDTO  trustStoreDTO);

    TrustStoreDTO trustStoreEntryToTrustStoreDTO(TrustStoreEntry trustStoreEntry);

    List<TrustStoreDTO> trustStoreEntriesToTrustStoresDTO(List<TrustStoreEntry> trustStoreEntries);

    List<PartyDTO> partiesToPartiesDTO(List<Party> parties);

    List<ProcessDTO> processListToProcessesDTO(List<Process> processList);
    Process processDTOToProcess(ProcessDTO processDTO);

    SecurityProfileDTO securityProfileApiToDTO(SecurityProfile securityProfile);

    SecurityProfile securityProfileDTOToApi(SecurityProfileDTO securityProfileDTO);

    CertificatePurposeDTO certificatePurposeApiToDTO(CertificatePurpose certificatePurpose);

    CertificatePurpose certificatePurposeDTOToApi(CertificatePurposeDTO certificatePurposeDTO);

    PartInfoDTO partInfoToDto(PartInfo partInfo);

    PropertyDTO partPropertyToDto(PartProperty partProperty);

    default PartPropertiesDTO map(Set<PartProperty> partProperties) {
        if(partProperties == null) {
            return null;
        }
        PartPropertiesDTO result = new PartPropertiesDTO();
        Set<PropertyDTO> properties = new HashSet<>();
        for (PartProperty partProperty : partProperties) {
            properties.add(partPropertyToDto(partProperty));
        }
        result.setProperty(properties);


        return result;
    }

    AuthenticationEntity pluginUserDTOToAuthenticationEntity(PluginUserDTO pluginUserDTO);

    KeyStoreContentInfoDTO keyStoreContentInfoToKeyStoreContentInfoDTO(KeyStoreContentInfo content);

    KeyStoreContentInfo keyStoreContentInfoDTOToKeyStoreContentInfo(KeyStoreContentInfoDTO contentInfoDTO);

    VersionInfoDTO versionInfoToVersionInfoDTO(VersionInfo versionInfo);

    JmsQueuesInfoDTO jmsQueuesInfoToJmsQueuesInfoDTO(JmsQueuesInfo jmsQueuesInfo);

    AlertsCountsDTO alertsCountsToAlertsCountsDTO(AlertsCounts alertsCounts);

    MessagesByStatusCountsDTO messagesByStatusCountsToMessagesByStatusCountsDTO(MessagesByStatusCounts messagesByStatusCounts);
}
