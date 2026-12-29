package com.springboot.api.expensetracker.profile;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Links to the profile picture and background. Null leaves one as it is; an empty string removes it. */
public record PhotosRequest(
        @Size(max = 255, message = "Picture link is too long")
        @Pattern(regexp = "^$|^https://\\S+$", message = "Picture link must start with https://") String avatarUrl,
        @Size(max = 255, message = "Background link is too long")
        @Pattern(regexp = "^$|^https://\\S+$", message = "Background link must start with https://") String backgroundUrl) {
}
