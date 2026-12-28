package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * One message in a chat: text, a shared deal post, or both. The shared post is a plain id, not a foreign key, so a
 * deleted post leaves the message in place and the app shows the card as no longer available.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "direct_messages",
        indexes = @Index(name = "ix_direct_messages_conversation", columnList = "conversation_id,id"))
public class DirectMessage {

    public static final int MAX_BODY = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Conversation conversation;

    @Column(name = "conversation_id", insertable = false, updatable = false)
    private Long conversationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel sender;

    @Column(name = "sender_id", insertable = false, updatable = false)
    private Long senderId;

    @Column(length = MAX_BODY)
    private String body;

    private Long sharedPostId;

    @Column(nullable = false)
    private Instant createdAt;
}
