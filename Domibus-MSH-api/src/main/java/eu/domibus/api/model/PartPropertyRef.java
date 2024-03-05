package eu.domibus.api.model;

import javax.persistence.*;
import java.io.Serializable;

/**
 * @author Ion Perpegel
 * @since 5.0.8
 */
@Entity
@Table(name = "TB_PART_PROPERTIES")
public class PartPropertyRef implements Serializable {

    @Id
    @Column(name = "PART_INFO_PROPERTY_FK")
    protected Long propertyId;

    @Id
    @ManyToOne(fetch = FetchType.EAGER, cascade = CascadeType.PERSIST)
    @JoinColumn(name = "PART_INFO_ID_FK")
    private PartInfo partInfo;

    public PartInfo getPartInfo() {
        return partInfo;
    }

    public void setPartInfo(PartInfo partInfo) {
        this.partInfo = partInfo;
    }

    public Long getPropertyId() {
        return propertyId;
    }

    public void setPropertyId(Long partPropertyRef) {
        this.propertyId = partPropertyRef;
    }

}
