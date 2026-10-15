package eu.domibus.api.payload;

import eu.domibus.api.model.DatabasePartition;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartInfoDto;
import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.UserMessage;
import eu.domibus.api.model.PayloadType;

import java.io.InputStream;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

/**
 * @author François Gautier
 * @since 5.0
 */
public interface PartInfoService {

    void create(PartInfo partInfo, UserMessage userMessage);

    List<PartInfo> findPartInfo(UserMessage userMessage);

    List<PartInfo> findPartInfo(long entityId);

    /**
     * Find PartInfo for multiple messages in a single batch query.
     * This is more efficient than calling findPartInfo for each message individually.
     * 
     * @param messageEntityIds list of message entity IDs
     * @return map of message entity ID to list of PartInfo for that message
     */
    Map<Long, List<PartInfo>> findPartInfoForMessages(List<Long> messageEntityIds);

    Long findPartInfoTotalLength(long entityId);

    PartInfo findPartInfo(Long messageEntityId, String cid);

    void clearPayloadData(long entityId);

    void clearFileSystemPayloadsPartInfo(List<PartInfo> partInfos);

    void clearFileSystemPayloads(List<PartInfoDto> partInfos);

    void deletePayloadFiles(List<PartInfoDto> filenames);

    List<PartInfoDto> findFileSystemPayloadFilenames(List<Long> userMessageEntityIds);

    /**
     * The length of the payloads is ONLY accessible here with the fsPlugin
     * The other plugin will return {@code false}
     * see EDELIVERY-14202
     *
     * @param partInfos of the userMessage
     * @return {@code true} if the sum of the payload length > {@link eu.domibus.api.property.DomibusPropertyMetadataManagerSPI#DOMIBUS_DISPATCHER_SPLIT_AND_JOIN_PAYLOADS_SCHEDULE_THRESHOLD}
     */
    boolean scheduleSourceMessagePayloads(List<PartInfo> partInfos);

    void loadBinaryData(PartInfo partInfo);

    void deleteAllPayloadFromFileSystem(List<DatabasePartition> toDeletePartitionNames);

    String getPayloadFolder(long entityId);

    String getPayloadFolder(ZonedDateTime currentDate);

    /**
     * Store payload content for an existing PartInfo.
     * Used for deferred payload upload when message was created with empty attachments.
     *
     * @param userMessage     The UserMessage entity (passed to avoid duplicate database queries)
     * @param cid             The content ID (href) of the attachment
     * @param content         The payload content as input stream
     * @param mimeType        The MIME type of the payload
     * @param payloadType     The type of payload operation (MANUAL_UPLOAD or REFERENCE)
     * @since 5.2
     */
    void storePayloadContent(UserMessage userMessage, String cid, InputStream content, String mimeType, PayloadType payloadType);

    /**
     * Updates payload type and processing state for an existing payload.
     *
     * @param messageEntityId The internal Domibus message entity ID
     * @param cid             The content ID (href) of the attachment
     * @param payloadType     The payload operation type
     * @param processingState The payload processing lifecycle state
     * @since 5.2.1
     */
    void updatePayloadProcessingState(Long messageEntityId, String cid, PayloadType payloadType, PayloadProcessingState processingState, String processingDetail);

    /**
     * Returns true when payload content is still missing for the given part.
        * Lifecycle state is authoritative: only COMPLETED means available.
     * <p>
     * This is storage-agnostic and valid for DB, file system and external repositories.
     */
    boolean hasMissingContent(PartInfo partInfo);

    /**
     * Returns the payload content in clear, as sent by the user: gzip is removed if the payload is sent compressed on the wire.
     * Throws {@link DomibusPayloadException} if the payload content is not available or cannot be read.
     */
    InputStream getClearPayloadInputStream(PartInfo partInfo);

    /**
     * Returns the MIME type of the payload in clear: the MimeType property if the payload is sent compressed on the wire,
     * otherwise the PartInfo mime. A payload sent compressed without MimeType property gets application/octet-stream.
     */
    String getClearMimeType(PartInfo partInfo);


    /**
     * Check if all payloads for a message have content uploaded.
     *
     * @param messageEntityId The internal Domibus message entity ID
     * @return true if all payloads have lifecycle state {@code COMPLETED}, false otherwise
     * @since 5.2
     */
    boolean areAllPayloadsUploaded(Long messageEntityId);
}
