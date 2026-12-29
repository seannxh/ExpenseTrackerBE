package com.springboot.api.expensetracker.profile;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ShowcaseController {

    private final ShowcaseService showcases;

    public ShowcaseController(ShowcaseService showcases) {
        this.showcases = showcases;
    }

    /** A profile page: hidden unless you follow each other, and then only what its owner shares. */
    @GetMapping("/people/{username}/showcase")
    public ShowcaseResponse showcase(@PathVariable String username, Authentication auth) {
        return showcases.showcase(username, auth.getName());
    }

    @GetMapping("/profile/privacy")
    public PrivacySettings privacy(Authentication auth) {
        return showcases.privacy(auth.getName());
    }

    @PutMapping("/profile/privacy")
    public PrivacySettings updatePrivacy(@RequestBody PrivacySettings change, Authentication auth) {
        return showcases.updatePrivacy(change, auth.getName());
    }

    @PutMapping("/profile/photos")
    public ShowcaseResponse updatePhotos(@Valid @RequestBody PhotosRequest request, Authentication auth) {
        return showcases.updatePhotos(request, auth.getName());
    }
}
