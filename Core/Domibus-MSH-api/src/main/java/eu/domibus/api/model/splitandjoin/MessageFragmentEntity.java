package eu.domibus.api.model.splitandjoin;

import eu.domibus.api.model.AbstractNoGeneratedPkEntity;
import eu.domibus.api.model.UserMessage;

import jakarta.persistence.*;

/**
 * Entity class for storing message fragments
 *
 * @author Cosmin Baciu
 * @since 4.1
 */
@Entity
@Table(name = "TB_SJ_MESSAGE_FRAGMENT")
@NamedQueries({
        @NamedQuery(name = "MessageFragmentEntity.deleteByMessageIds", query = "delete from MessageFragmentEntity mf where mf.entityId in :IDS"),
        @NamedQuery(name = "MessageFragmentEntity.deleteByGroupIds", query = "delete from MessageFragmentEntity mf where mf.group.entityId in :GROUP_IDS"),
        @NamedQuery(name = "MessageFragmentEntity.findUserMessageLogsBySourceMessageIds",
                query = "select new eu.domibus.api.model.UserMessageLogDto(um.entityId, um.messageId, uml.backend, um.action.value, um.service.type, um.service.value) " +
                        "from MessageFragmentEntity mf, UserMessageLog uml join uml.userMessage um " +
                        "where mf.userMessage.entityId = um.entityId and mf.group.sourceMessage.entityId in :SOURCE_MESSAGE_IDS")
})
public class MessageFragmentEntity extends AbstractNoGeneratedPkEntity {

    @Column(name = "FRAGMENT_NUMBER")
    protected Long fragmentNumber;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ID_PK")
    @MapsId
    private UserMessage userMessage;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "GROUP_ID_FK")
    protected MessageGroupEntity group;

    public Long getFragmentNumber() {
        return fragmentNumber;
    }

    public void setFragmentNumber(Long fragmentNumber) {
        this.fragmentNumber = fragmentNumber;
    }

    public MessageGroupEntity getGroup() {
        return group;
    }

    public void setGroup(MessageGroupEntity group) {
        this.group = group;
    }

    public UserMessage getUserMessage() {
        return userMessage;
    }

    public void setUserMessage(UserMessage userMessage) {
        this.userMessage = userMessage;
    }
}
