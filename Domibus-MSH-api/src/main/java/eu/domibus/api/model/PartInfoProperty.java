package eu.domibus.api.model;

import eu.domibus.api.ebms3.model.Ebms3Property;
import eu.domibus.api.payload.PartInfoService;
import eu.domibus.api.spring.SpringContextProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.apache.commons.lang3.builder.ToStringBuilder;

import javax.activation.DataHandler;
import javax.persistence.*;
import java.util.Objects;
import java.util.Set;


@Entity
@Table(name = "TB_PART_PROPERTIES")
public class PartInfoProperty extends AbstractBaseEntity implements Comparable<PartInfoProperty> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartInfoProperty.class);

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "USER_MESSAGE_ID_FK")
    protected UserMessage userMessage;

    @ManyToOne( fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @JoinColumn(name = "PART_INFO_ID_FK")
    protected PartInfo partInfo;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    @JoinColumn(name = "PART_INFO_PROPERTY_FK", referencedColumnName = "ID_PK")
    protected PartProperty partProperty; //NOSONAR

//    @ManyToMany(fetch = FetchType.LAZY)
//    @JoinTable(name = "TB_PART_PROPERTIES",
//            joinColumns = @JoinColumn(name = "PART_INFO_ID_FK"),
//            inverseJoinColumns = @JoinColumn(name = "PART_INFO_PROPERTY_FK")
//    )
//    protected Set<PartProperty> partProperties; //NOSONAR
//
//    @OneToOne(cascade = CascadeType.ALL)
//    @JoinColumn(name = "PART_INFO_PROPERTY_FK", referencedColumnName = "ID_PK")
//    protected PartProperties partProperties; //NOSONAR

    public UserMessage getUserMessage() {
        return userMessage;
    }

    public void setUserMessage(UserMessage userMessage) {
        this.userMessage = userMessage;
    }

    public PartInfo getPartInfo() {
        return partInfo;
    }

    public void setPartInfo(PartInfo partInfo) {
        this.partInfo = partInfo;
    }

    public PartProperty getPartProperty() {
        return partProperty;
    }

    public void setPartProperty(PartProperty partProperty) {
        this.partProperty = partProperty;
    }

    @Override
    public int compareTo(final PartInfoProperty o) {
        return this.hashCode() - o.hashCode();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        PartInfoProperty that = (PartInfoProperty) o;
        return Objects.equals(userMessage, that.userMessage) && Objects.equals(partInfo, that.partInfo) && Objects.equals(partProperty, that.partProperty);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), userMessage, partInfo, partProperty);
    }
}
