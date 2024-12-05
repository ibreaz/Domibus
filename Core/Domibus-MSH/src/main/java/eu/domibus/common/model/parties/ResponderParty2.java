package eu.domibus.common.model.parties;

import eu.domibus.api.model.AbstractBaseEntity;

import javax.persistence.*;

@Entity
@Table(name = "TB_PM_JOIN_PROCESS_RESP_PARTY")
public class ResponderParty2 extends AbstractBaseEntity {

    @Column(name = "PROCESS_FK")
    protected Long process;

    @ManyToOne
    @JoinColumn(name = "PARTY_FK")
    protected Party2 party;

    public Party2 getParty() {
        return party;
    }

    public void setParty(Party2 party) {
        this.party = party;
    }

    public Long getProcess() {
        return process;
    }

    public void setProcess(Long process) {
        this.process = process;
    }
}