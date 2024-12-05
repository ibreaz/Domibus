package eu.domibus.core.party;

import eu.domibus.common.model.parties.Party2;
import eu.domibus.core.dao.BasicDao;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.persistence.Query;
import java.util.List;

@Repository
public class PartyDao extends BasicDao<Party2> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartyDao.class);

    public PartyDao() {
        super(Party2.class);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void deleteByName(String name) {
        Query query = em.createNamedQuery("Party2.deleteByName");
        query.setParameter("NAME", name);
        query.executeUpdate();
    }

    public List<Party2> findDynamicParties() {
        return this.findAll().stream()
                .filter(party2 -> BooleanUtils.isTrue(party2.isDynamic()))
                .collect(java.util.stream.Collectors.toList());
    }

    public Party2 findDynamicParty(String partyName) {
        return this.findAll().stream()
                .filter(party2 -> StringUtils.equalsIgnoreCase(party2.getName(), partyName))
                .findFirst().orElse(null);
    }

    @Override
    @Transactional
    public void flush() {
        super.flush();
        this.em.clear(); // TODO: do we still need this??
    }

    public void clear() {
        this.em.clear();
    }
}