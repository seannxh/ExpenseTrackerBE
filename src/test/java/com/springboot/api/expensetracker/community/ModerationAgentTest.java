package com.springboot.api.expensetracker.community;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModerationAgentTest {

    private final ModerationAgent agent = new ModerationAgent(null, new ObjectMapper());

    @Test
    void readsAWellFormedVerdict() {
        var r = agent.parse("```json\n{\"verdict\":\"remove\",\"rule\":\"scam\",\"reason\":\"asks for money first\"}\n```");
        assertEquals(ModerationVerdict.REMOVE, r.verdict());
        assertEquals("scam", r.rule());
    }

    @Test
    void anythingElseIsAHold() {
        assertEquals(ModerationVerdict.HOLD, agent.parse("Sure, looks fine!").verdict());
        assertEquals(ModerationVerdict.HOLD, agent.parse("{\"verdict\":\"approve\"}").verdict());
        assertEquals(ModerationVerdict.HOLD, agent.parse(null).verdict());
        assertEquals("none", agent.parse("{\"verdict\":\"allow\",\"rule\":\"made up\"}").rule());
    }
}
