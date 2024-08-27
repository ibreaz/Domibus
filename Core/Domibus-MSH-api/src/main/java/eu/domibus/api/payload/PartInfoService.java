package eu.domibus.api.payload;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.UserMessage;

import java.util.List;

/**
 * @author François Gautier
 * @since 5.0
 */
public interface PartInfoService {

    void create(PartInfo partInfo, UserMessage userMessage);

    List<PartInfo> findPartInfo(UserMessage userMessage);

    List<PartInfo> findPartInfo(long entityId);

    Long findPartInfoTotalLength(long entityId);

    PartInfo findPartInfo(Long messageEntityId, String cid);

    /**
     *
     * @param entityId
     * @return {@link Runnable} to delete Files on the file system after the end of the current transaction
     */
    Runnable clearPayloadData(long entityId);

    /**
     *
     * @param partInfos
     * @return {@link Runnable} to delete Files on the file system after the end of the current transaction
     */
    Runnable clearFileSystemPayloads(List<PartInfo> partInfos);

    void deletePayloadFiles(List<String> filenames);

    List<String> findFileSystemPayloadFilenames(List<Long> userMessageEntityIds);

    boolean scheduleSourceMessagePayloads(List<PartInfo> partInfos);

    void loadBinaryData(PartInfo partInfo);
}
