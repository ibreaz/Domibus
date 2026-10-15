package eu.domibus.core.message;

import eu.domibus.api.model.PayloadProcessingState;
import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartInfoDto;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.PartPropertyRef;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.core.message.dictionary.PartPropertyDao;
import eu.domibus.core.message.mapper.PartInfoStorageFieldsMapper;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.collections.CollectionUtils;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author François Gautier
 * @since 5.0
 */
@Repository
public class PartInfoDao extends BasicDao<PartInfo> {
    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfoDao.class);

    public enum PayloadStorageUpdateOutcome {
        UPDATED,
        SKIPPED_ALREADY_SUCCEEDED,
        NOT_FOUND
    }

    private final PartPropertyDao partPropertyDao;
    private final PartInfoStorageFieldsMapper partInfoStorageFieldsMapper;

    public PartInfoDao(PartPropertyDao partPropertyDao, PartInfoStorageFieldsMapper partInfoStorageFieldsMapper) {
        super(PartInfo.class);
        this.partPropertyDao = partPropertyDao;
        this.partInfoStorageFieldsMapper = partInfoStorageFieldsMapper;
    }

    public List<PartInfo> findPartInfoByUserMessageEntityId(final Long userMessageEntityId) {
        final Query query = this.em.createNamedQuery("PartInfo.findPartInfos");
        query.setParameter("ENTITY_ID", userMessageEntityId);
        List<PartInfo> partInfos = query.getResultList();
        partInfos.forEach(this::completeLoadedPartInfo);
        return partInfos;
    }

    /**
     * Find PartInfo for multiple messages in a single batch query.
     * 
     * @param userMessageEntityIds list of message entity IDs
     * @return list of all PartInfos for the given messages
     */
    public List<PartInfo> findPartInfoByUserMessageEntityIds(final List<Long> userMessageEntityIds) {
        if (userMessageEntityIds == null || userMessageEntityIds.isEmpty()) {
            return Collections.emptyList();
        }
        
        final TypedQuery<PartInfo> query = this.em.createNamedQuery("PartInfo.findPartInfosByUserMessageEntityIds", PartInfo.class);
        query.setParameter("ENTITY_IDS", userMessageEntityIds);
        List<PartInfo> partInfos = query.getResultList();
        partInfos.forEach(this::completeLoadedPartInfo);
        return partInfos;
    }

    public PartInfo findPartInfoByUserMessageEntityIdAndCid(final Long userMessageEntityId, String cid) {
        final TypedQuery<PartInfo> query = this.em.createNamedQuery("PartInfo.findPartInfoByUserMessageEntityIdAndCid", PartInfo.class);
        query.setParameter("ENTITY_ID", userMessageEntityId);
        query.setParameter("CID", cid);
        PartInfo result = DataAccessUtils.singleResult(query.getResultList());
        completeLoadedPartInfo(result);
        return result;
    }

    public List<PartInfoDto> findFileSystemPayloadFilenames(List<Long> userMessageEntityIds) {
        TypedQuery<PartInfoDto> query = em.createNamedQuery("PartInfo.findFilenames", PartInfoDto.class);
        query.setParameter("ENTITY_IDS", userMessageEntityIds);
        return query.getResultList();
    }

    public List<PartInfoDto> findPartInfo(Long userMessageEntityId) {
        TypedQuery<PartInfoDto> query = em.createNamedQuery("PartInfo.findPartInfo", PartInfoDto.class);
        query.setParameter("ENTITY_ID", userMessageEntityId);
        return query.getResultList();
    }

    /**
     * Counts PartInfo entries that still have missing payload content for a message.
     * Payloads are considered missing until processingState becomes COMPLETED.
     */
    public long countMissingContentByUserMessageEntityId(final Long userMessageEntityId) {
        final TypedQuery<Long> query = this.em.createNamedQuery("PartInfo.countMissingContentByUserMessageEntityId", Long.class);
        query.setParameter("ENTITY_ID", userMessageEntityId);
        query.setParameter("MISSING_STATES", List.of(
                PayloadProcessingState.NOT_STARTED,
                PayloadProcessingState.IN_PROGRESS,
                PayloadProcessingState.FAILED
        ));
        Long result = query.getSingleResult();
        return result != null ? result : 0L;
    }

    @Transactional
    public void clearDatabasePayloads(final List<Long> entityIds) {
        final Query emptyQuery = em.createNamedQuery("PartInfo.emptyPayloads");
        emptyQuery.setParameter("ENTITY_IDS", entityIds);
        emptyQuery.executeUpdate();
    }

    public List<Long> findPartInfoLengthByUserMessageEntityId(final Long userMessageEntityId) {
        final Query query = this.em.createNamedQuery("PartInfo.findPartInfosLength");
        query.setParameter("ENTITY_ID", userMessageEntityId);
        return query.getResultList();
    }

    /**
     * Updates only payload-storage related fields on an existing managed {@link PartInfo} entity.
     * <p>
     * This method is intentionally whitelist-based to avoid unintended updates on unrelated fields.
     *
     * @param sourcePartInfo source containing the payload storage values to copy
     * @return {@code true} when an existing entity was found and updated, {@code false} otherwise
     */
    @Transactional
    public boolean updatePayloadStorageFields(PartInfo sourcePartInfo) {
        if (sourcePartInfo == null || sourcePartInfo.getEntityId() <= 0) {
            return false;
        }

        PartInfo managedPartInfo = em.find(PartInfo.class, sourcePartInfo.getEntityId());
        if (managedPartInfo == null) {
            return false;
        }

        partInfoStorageFieldsMapper.copyPayloadStorageFields(sourcePartInfo, managedPartInfo);
        persistMissingPartPropertyRefs(sourcePartInfo, managedPartInfo);

        return true;
    }

    /**
     * Updates payload-storage fields while preserving terminal COMPLETED lifecycle state.
     * A FAILED source state must not overwrite an already COMPLETED managed state.
     */
    @Transactional
    public PayloadStorageUpdateOutcome updatePayloadStorageFieldsWithSucceededGuard(PartInfo sourcePartInfo) {
        if (sourcePartInfo == null || sourcePartInfo.getEntityId() <= 0) {
            return PayloadStorageUpdateOutcome.NOT_FOUND;
        }

        PartInfo managedPartInfo = em.find(PartInfo.class, sourcePartInfo.getEntityId());
        if (managedPartInfo == null) {
            return PayloadStorageUpdateOutcome.NOT_FOUND;
        }

        if (managedPartInfo.getProcessingState() == PayloadProcessingState.COMPLETED
                && sourcePartInfo.getProcessingState() == PayloadProcessingState.FAILED) {
            LOG.debug("Skip payload storage update for partInfoEntityId=[{}]: managed state is already COMPLETED", sourcePartInfo.getEntityId());
            return PayloadStorageUpdateOutcome.SKIPPED_ALREADY_SUCCEEDED;
        }

        partInfoStorageFieldsMapper.copyPayloadStorageFields(sourcePartInfo, managedPartInfo);
        persistMissingPartPropertyRefs(sourcePartInfo, managedPartInfo);
        return PayloadStorageUpdateOutcome.UPDATED;
    }

    private void persistMissingPartPropertyRefs(PartInfo sourcePartInfo, PartInfo managedPartInfo) {
        if (CollectionUtils.isEmpty(sourcePartInfo.getPartProperties())) {
            return;
        }

        TypedQuery<Long> query = em.createQuery(
                "select ref.propertyId from PartPropertyRef ref where ref.partInfo = :partInfo",
                Long.class);
        query.setParameter("partInfo", managedPartInfo);
        HashSet<Long> existingPropertyIds = new HashSet<>(query.getResultList());

        for (PartProperty partProperty : sourcePartInfo.getPartProperties()) {
            Long propertyId = partProperty.getEntityId();
            if (propertyId == null || existingPropertyIds.contains(propertyId)) {
                continue;
            }

            PartPropertyRef partPropertyRef = new PartPropertyRef();
            partPropertyRef.setPartInfo(managedPartInfo);
            partPropertyRef.setPropertyId(propertyId);
            em.persist(partPropertyRef);
            existingPropertyIds.add(propertyId);
        }
    }

    private void completeLoadedPartInfo(PartInfo partInfo) {
        setPartProperties(partInfo);
        loadBinaryIfMissing(partInfo);
    }

    /**
     * Keeps a data handler already set, e.g. the one received from the plugin when the entity is still in the persistence context.
     * The part properties must be loaded before, as they decide if the stored content is decompressed.
     */
    private void loadBinaryIfMissing(PartInfo partInfo) {
        if (partInfo == null) {
            LOG.debug("partInfo is null");
            return;
        }
        if (partInfo.getPayloadDatahandler() != null) {
            LOG.debug("Payload data handler already set for payload [{}]", partInfo.getHref());
            return;
        }
        partInfo.loadBinary();
    }

    private void setPartProperties(PartInfo partInfo) {
        if (partInfo == null) {
            LOG.debug("partInfo is null");
            return;
        }
        if (CollectionUtils.isEmpty(partInfo.getPartPropertyRefs())) {
            LOG.debug("partInfo property refs is null or empty");
            return;
        }
        final List<Long> entityIDs = partInfo.getPartPropertyRefs().stream().map(PartPropertyRef::getPropertyId).collect(Collectors.toList());
        LOG.debug("Getting PartProperty collection for entity IDs: [{}]", entityIDs);
        List<PartProperty> partProperties = partPropertyDao.findByEntityIDs(entityIDs);
        partInfo.setPartProperties(new HashSet<>(partProperties));
    }
}
