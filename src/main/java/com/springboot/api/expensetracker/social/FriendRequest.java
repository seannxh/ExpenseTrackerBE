package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.model.UserModel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import jakarta.persistence.*;
import java.time.Instant;

/** A friend request waiting for an answer. Accepting or declining deletes it; so does deleting either account. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "friend_requests",
        uniqueConstraints = @UniqueConstraint(name = "uk_friend_requests_pair", columnNames = {"sender_id", "recipient_id"}),
        indexes = @Index(name = "ix_friend_requests_recipient", columnList = "recipient_id"))
public class FriendRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel sender;

    @Column(name = "sender_id", insertable = false, updatable = false)
    private Long senderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false, columnDefinition = "BIGINT")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private UserModel recipient;

    @Column(name = "recipient_id", insertable = false, updatable = false)
    private Long recipientId;

    @Column(nullable = false)
    private Instant createdAt;
}
