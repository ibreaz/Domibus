package eu.domibus.common.model.parties;

import eu.domibus.api.model.AbstractBaseEntity;
import org.apache.commons.lang3.StringUtils;

import javax.persistence.*;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "TB_PM_PARTY")
@NamedQueries({
        @NamedQuery(name = "Party2.deleteByName", query = "delete from Party2 p where p.name = :NAME")
})
//@Audited(withModifiedFlag = true)
//@RevisionLogicalName(value = "Party", auditOrder = 1)
public class Party2 extends AbstractBaseEntity {

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "FK_PARTY")
    protected List<Identifier2> identifiers; //NOSONAR

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "PARTY_FK")
    protected List<InitiatorParty2> initiatorList; //NOSONAR

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumn(name = "PARTY_FK")
    protected List<ResponderParty2> responderList; //NOSONAR

    @Column(name = "FK_BUSINESSPROCESS")//TODO:HASH!
    protected Long businessProcess;

    @Column(name = "NAME")
    protected String name;

    @Column(name = "USERNAME")
    protected String userName;

    @Column(name = "PASSWORD")//TODO:HASH!
    protected String password;

    @Column(name = "ENDPOINT")
    protected String endpoint;

    @Column(name = "`DYNAMIC`")
    protected Boolean dynamic;

    @Transient
    protected List<String> processNamesWherePartyIsInitiator = new ArrayList<>();
    @Transient
    protected List<String> processNamesWherePartyIsResponder = new ArrayList<>();


    public List<String> getProcessNamesWherePartyIsInitiator() {
        return processNamesWherePartyIsInitiator;
    }

    public void setProcessNamesWherePartyIsInitiator(List<String> processNamesWherePartyIsInitiator) {
        this.processNamesWherePartyIsInitiator = processNamesWherePartyIsInitiator;
    }

    public List<String> getProcessNamesWherePartyIsResponder() {
        return processNamesWherePartyIsResponder;
    }

    public void setProcessNamesWherePartyIsResponder(List<String> processNamesWherePartyIsResponder) {
        this.processNamesWherePartyIsResponder = processNamesWherePartyIsResponder;
    }

    public List<Identifier2> getIdentifiers() {
        if (this.identifiers == null) {
            this.identifiers = new ArrayList<>();
        }
        return this.identifiers;
    }

    public void setIdentifiers(List<Identifier2> identifiers) {
        this.identifiers = identifiers;
    }

    public String getName() {
        return this.name;
    }

    public void setName(final String value) {
        this.name = value;
    }


    public String getUserName() {
        return this.userName;
    }

    public void setUserName(final String value) {
        this.userName = value;
    }


    public String getPassword() {
        return this.password;
    }

    public void setPassword(final String value) {
        this.password = value;
    }

    public String getEndpoint() {
        return this.endpoint;
    }

    public void setEndpoint(final String value) {
        this.endpoint = value;
    }

    public Boolean isDynamic() {
        return dynamic;
    }

    public void setDynamic(Boolean dynamic) {
        this.dynamic = dynamic;
    }

    public Long getBusinessProcess() {
        return businessProcess;
    }

    public void setBusinessProcess(Long businessProcess) {
        this.businessProcess = businessProcess;
    }

    public List<InitiatorParty2> getInitiatorList() {
        if (initiatorList == null) {
            initiatorList = new ArrayList<>();
        }
        return initiatorList;
    }

    public void setInitiatorList(List<InitiatorParty2> initiatorList) {
        this.initiatorList = initiatorList;
    }

    public List<ResponderParty2> getResponderList() {
        if (responderList == null) {
            responderList = new ArrayList<>();
        }
        return responderList;
    }

    public void setResponderList(List<ResponderParty2> responderList) {
        this.responderList = responderList;
    }

    @Override
    public boolean equals(Object otherParty) {
        if (this == otherParty) return true;

        if (otherParty == null || getClass() != otherParty.getClass()) return false;

        if (!super.equals(otherParty)) return false;

        Party2 party = (Party2) otherParty;

        return StringUtils.equalsIgnoreCase(name, party.name);
    }

    @Override
    public int hashCode() {
        int result = super.hashCode();
        if (identifiers != null) {
            result = 31 * result + identifiers.hashCode();
        }
        if (name != null) {
            result = 31 * result + name.hashCode();
        }
        return result;
    }

    @Override
    public String toString() {
        return "Party2(entityId=" + this.getEntityId() + ", name=" + this.getName() + ", endpoint=" + this.getEndpoint() + ", dynamic=" + this.isDynamic() + ")";
    }
}
