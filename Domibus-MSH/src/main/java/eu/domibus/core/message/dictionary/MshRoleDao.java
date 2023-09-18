package eu.domibus.core.message.dictionary;

import eu.domibus.api.model.MSHRole;
import eu.domibus.api.model.MSHRoleEntity;
import eu.domibus.core.dao.SingleValueDictionaryDao;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;

import javax.persistence.TypedQuery;
import javax.transaction.Transactional;

/**
 * @author Cosmin Baciu
 * @since 5.0
 */
@Repository
public class MshRoleDao extends SingleValueDictionaryDao<MSHRoleEntity> {

    public MshRoleDao() {
        super(MSHRoleEntity.class);
    }

    @Transactional
    public MSHRoleEntity findOrCreate(final MSHRole role) {
        if(role == null) {
            return null;
        }

        MSHRoleEntity mshRoleEntity = findByRole(role);
        if (mshRoleEntity != null) {
            return mshRoleEntity;
        }
        MSHRoleEntity entity = new MSHRoleEntity();
        entity.setRole(role);
        create(entity);
        return entity;
    }

    public MSHRoleEntity findByRole(final MSHRole role) {
        return getEntity(role);
    }

    @Override
    public MSHRoleEntity findByValue(final String role) {
        return getEntity(role);
    }

    private MSHRoleEntity getEntity(Object role) {
        final TypedQuery<MSHRoleEntity> query = this.em.createNamedQuery("MSHRoleEntity.findByValue", MSHRoleEntity.class);
        query.setParameter("ROLE", role);
        return DataAccessUtils.singleResult(query.getResultList());
    }
}
