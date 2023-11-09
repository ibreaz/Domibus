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
public class PartProperties extends AbstractBaseEntity implements Comparable<PartProperties> {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(PartProperties.class);

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "USER_MESSAGE_ID_FK")
    protected UserMessage userMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PART_INFO_ID_FK")
    protected PartInfo partInfo;

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "PART_INFO_PROPERTY_FK")
    protected Set<PartProperty> partProperties; //NOSONAR

    public UserMessage getUserMessage() {
        return userMessage;
    }

    public void setUserMessage(UserMessage userMessage) {
        this.userMessage = userMessage;
    }

    public Set<PartProperty> getPartProperties() {
        return partProperties;
    }

    public void setPartProperties(Set<PartProperty> partProperties) {
        this.partProperties = partProperties;
    }

    @Override
    public String toString() {
        return new ToStringBuilder(this)
                .append("partProperties", partProperties)
                .toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;

        if (o == null || getClass() != o.getClass()) return false;

        PartProperties partProperties = (PartProperties) o;

        return new EqualsBuilder()
                .appendSuper(super.equals(o))
                .isEquals();
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder(17, 37)
                .appendSuper(super.hashCode())
                .toHashCode();
    }

    @Override
    public int compareTo(final PartProperties o) {
        return this.hashCode() - o.hashCode();
    }
}
