package eu.domibus.api.model;

import javax.persistence.*;
import java.io.Serializable;

/**
 * @author Ion Perpegel
 * @since 5.0.8
 */
@Entity
@Table(name = "TB_PART_PROPERTIES")
@NamedQueries({
})
public class PartPropertyRef implements Serializable {

    @Id
    @Column(name = "PART_INFO_PROPERTY_FK")
    protected Long propertyId;

    @Id
    @Column(name = "PART_INFO_ID_FK")
    protected Long partInfoId;

    public Long getPropertyId() {
        return propertyId;
    }

    public void setPropertyId(Long partPropertyRef) {
        this.propertyId = partPropertyRef;
    }

    public Long getPartInfoId() {
        return partInfoId;
    }

    public void setPartInfoId(Long partInfoRef) {
        this.partInfoId = partInfoRef;
    }
}
