package com.springboot.api.expensetracker.social;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MessagePreviewTest {

    @Test
    void aLongPreviewNeverCutsAnEmojiInHalf() {
        String text = "a".repeat(MessageService.PREVIEW_LENGTH - 2) + "😀😀😀";
        String preview = MessageService.shorten(text);
        assertThat(preview).endsWith("😀…");
        assertThat(preview.codePointCount(0, preview.length())).isEqualTo(MessageService.PREVIEW_LENGTH);
        assertThat(MessageService.shorten("short 😀")).isEqualTo("short 😀");
    }
}
