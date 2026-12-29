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

    /** Upload a profile picture ({@code avatar}) or cover photo ({@code cover}). */
    @PostMapping(value = "/profile/photo/{kind}", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ShowcaseResponse uploadPhoto(@PathVariable String kind, @RequestParam("image") org.springframework.web.multipart.MultipartFile image,
                                        Authentication auth) throws java.io.IOException {
        return showcases.uploadPhoto(kindOf(kind), image.getBytes(), auth.getName());
    }

    @DeleteMapping("/profile/photo/{kind}")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void removePhoto(@PathVariable String kind, Authentication auth) {
        showcases.removePhoto(kindOf(kind), auth.getName());
    }

    @GetMapping("/people/{username}/photo/{kind}")
    public org.springframework.http.ResponseEntity<byte[]> photo(@PathVariable String username, @PathVariable String kind,
                                                                 Authentication auth) {
        ProfileImage img = showcases.photo(username, kindOf(kind), auth.getName());
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(img.getContentType()))
                .cacheControl(org.springframework.http.CacheControl.noCache().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(img.getData());
    }

    /** A home or car photo, shown under the same rule as the asset itself. */
    @GetMapping("/people/{username}/assets/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> assetPhoto(@PathVariable String username, @PathVariable Long id,
                                                                      Authentication auth) {
        AssetPhoto img = showcases.assetPhoto(username, id, auth.getName());
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(img.getContentType()))
                .cacheControl(org.springframework.http.CacheControl.noCache().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(img.getData());
    }

    private static ProfileImage.Kind kindOf(String kind) {
        return switch (kind) {
            case "avatar" -> ProfileImage.Kind.AVATAR;
            case "cover" -> ProfileImage.Kind.COVER;
            default -> throw com.springboot.api.expensetracker.exception.ApiException.notFound("Unknown photo");
        };
    }

    @PutMapping("/profile/photos")
    public ShowcaseResponse updatePhotos(@Valid @RequestBody PhotosRequest request, Authentication auth) {
        return showcases.updatePhotos(request, auth.getName());
    }
}
