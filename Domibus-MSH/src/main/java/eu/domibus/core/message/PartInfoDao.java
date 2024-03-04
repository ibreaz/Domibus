package eu.domibus.core.message;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartProperty;
import eu.domibus.api.model.PartPropertyRef;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.core.message.dictionary.PartPropertyDao;
import org.hibernate.jpa.QueryHints;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;

import javax.persistence.Query;
import javax.persistence.TypedQuery;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author François Gautier
 * @since 5.0
 */
@Repository
public class PartInfoDao extends BasicDao<PartInfo> {

    @Autowired
    PartPropertyDao partPropertyDao;

    public PartInfoDao() {
        super(PartInfo.class);
    }

//    public List<PartInfo> findPartInfoByUserMessageEntityId(final Long userMessageEntityId) {
//        final Query query = this.em.createNamedQuery("PartInfo.findPartInfos");
//        query.setParameter("ENTITY_ID", userMessageEntityId);
//        query.setHint(QueryHints.HINT_PASS_DISTINCT_THROUGH, false);
//        return query.getResultList();
//    }

    public List<PartInfo> findPartInfoByUserMessageEntityId(final Long userMessageEntityId) {
        final Query query = this.em.createNamedQuery("PartInfo.findPartInfos2");
        query.setParameter("ENTITY_ID", userMessageEntityId);
        query.setHint(QueryHints.HINT_PASS_DISTINCT_THROUGH, false);
        List<PartInfo> partInfos = query.getResultList();
        partInfos.forEach(partInfo -> {
            final List<Long> entityIDs = partInfo.getPartPropertyRefs().stream().map(PartPropertyRef::getPartPropertyRef).collect(Collectors.toList());
            List<PartProperty> partProperties = partPropertyDao.findByEntityIDs(entityIDs);
            partInfo.setPartProperties(new HashSet<>(partProperties));
        });
        return partInfos;
    }

    public PartInfo findPartInfoByUserMessageEntityIdAndCid(final Long userMessageEntityId, String cid) {
        final TypedQuery<PartInfo> query = this.em.createNamedQuery("PartInfo.findPartInfoByUserMessageEntityIdAndCid", PartInfo.class);
        query.setParameter("ENTITY_ID", userMessageEntityId);
        query.setParameter("CID", cid);
        query.setHint(QueryHints.HINT_PASS_DISTINCT_THROUGH, false);
        return DataAccessUtils.singleResult(query.getResultList());
    }

    public PartInfo findPartInfoByUserMessageIdAndCid(final String userMessageId, String cid) {
        final TypedQuery<PartInfo> query = this.em.createNamedQuery("PartInfo.findPartInfoByUserMessageIdAndCid", PartInfo.class);
        query.setParameter("MESSAGE_ID", userMessageId);
        query.setParameter("CID", cid);
        query.setHint(QueryHints.HINT_PASS_DISTINCT_THROUGH, false);
        return DataAccessUtils.singleResult(query.getResultList());
    }

    public List<String> findFileSystemPayloadFilenames(List<String> userMessageEntityIds) {
        TypedQuery<String> query = em.createNamedQuery("PartInfo.findFilenames", String.class);
        query.setParameter("MESSAGEIDS", userMessageEntityIds);
        return query.getResultList();
    }

    public void clearDatabasePayloads(final List<PartInfo> partInfos) {
        final Query emptyQuery = em.createNamedQuery("PartInfo.emptyPayloads");
        emptyQuery.setParameter("PARTINFOS", partInfos);
        emptyQuery.executeUpdate();
    }

    public List<Long> findPartInfoLengthByUserMessageEntityId(final Long userMessageEntityId) {
        final Query query = this.em.createNamedQuery("PartInfo.findPartInfosLength");
        query.setParameter("ENTITY_ID", userMessageEntityId);
        query.setHint(QueryHints.HINT_PASS_DISTINCT_THROUGH, false);
        return query.getResultList();
    }
}
