package eu.domibus.core.message;

import eu.domibus.api.model.PartInfo;
import eu.domibus.api.model.PartInfoProperty;
import eu.domibus.core.dao.BasicDao;
import org.hibernate.jpa.QueryHints;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Repository;

import javax.persistence.Query;
import javax.persistence.TypedQuery;
import java.util.List;

@Repository
public class PartInfoPropertyDao extends BasicDao<PartInfoProperty> {

    public PartInfoPropertyDao() {
        super(PartInfoProperty.class);
    }

}
