package eu.domibus.api.model;

import javax.persistence.*;
import java.io.Serializable;

/**
 * @author
 * @since
 */
@Entity
@Table(name = "TB_PART_PROPERTIES")
@NamedQueries({
})
public class PartPropertyRef implements Serializable {

    @Id
    @Column(name = "PART_INFO_PROPERTY_FK")
    protected Long partPropertyRef;


    @Id
    @Column(name = "PART_INFO_ID_FK")
    protected Long partInfoRef;

    public Long getPartPropertyRef() {
        return partPropertyRef;
    }

    public void setPartPropertyRef(Long partPropertyRef) {
        this.partPropertyRef = partPropertyRef;
    }

    public Long getPartInfoRef() {
        return partInfoRef;
    }

    public void setPartInfoRef(Long partInfoRef) {
        this.partInfoRef = partInfoRef;
    }
}
