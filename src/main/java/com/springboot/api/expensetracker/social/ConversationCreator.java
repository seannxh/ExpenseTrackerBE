package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Makes the conversation for a pair in its own transaction, so two friends messaging each other for the first time
 * at the same moment don't fail: the loser of the race just loads the winner's row.
 */
@Component
class ConversationCreator {

    private final ConversationRepository conversations;
    private final UserRepository users;
    private final Clock clock = Clock.systemUTC();

    ConversationCreator(ConversationRepository conversations, UserRepository users) {
        this.conversations = conversations;
        this.users = users;
    }

    /** Returns the new conversation's id. Throws DataIntegrityViolationException if the pair already has one. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long create(Long low, Long high) {
        Conversation c = new Conversation();
        c.setLowUser(users.getReferenceById(low));
        c.setLowUserId(low);
        c.setHighUser(users.getReferenceById(high));
        c.setHighUserId(high);
        c.setCreatedAt(Instant.now(clock));
        return conversations.saveAndFlush(c).getId();
    }
}
