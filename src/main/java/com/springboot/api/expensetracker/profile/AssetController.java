package com.springboot.api.expensetracker.profile;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assets")
public class AssetController {

    private final AssetService assets;
    private final NetWorthHistoryService history;
    private final com.springboot.api.expensetracker.repository.UserRepository users;

    public AssetController(AssetService assets, NetWorthHistoryService history,
                           com.springboot.api.expensetracker.repository.UserRepository users) {
        this.assets = assets;
        this.history = history;
        this.users = users;
    }

    /** Your net worth over time, one point a day: month, year or all. Only you can see it. */
    @GetMapping("/history")
    public java.util.List<NetWorthHistoryService.Point> history(@RequestParam(required = false) String range, Authentication auth) {
        Long userId = users.findByEmailIgnoreCase(auth.getName())
                .orElseThrow(() -> com.springboot.api.expensetracker.exception.ApiException.notFound("User not found")).getId();
        return history.history(userId, NetWorthHistoryService.rangeOf(range));
    }

    /** Your assets and debts, with your net worth. */
    @GetMapping
    public NetWorthResponse mine(Authentication auth) {
        return assets.mine(auth.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AssetResponse create(@Valid @RequestBody AssetRequest request, Authentication auth) {
        return assets.create(request, auth.getName());
    }

    @PutMapping("/{id}")
    public AssetResponse update(@PathVariable Long id, @Valid @RequestBody AssetRequest request, Authentication auth) {
        return assets.update(id, request, auth.getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, Authentication auth) {
        assets.delete(id, auth.getName());
    }

    /** Re-reads crypto wallets and prices, then returns your net worth. Slower than the plain list. */
    @PostMapping("/crypto/refresh")
    public NetWorthResponse refreshCrypto(Authentication auth) {
        return assets.withFreshCrypto(auth.getName());
    }

    /**
     * Pulls in balances from linked banks, 401k, Roth IRA and brokerage accounts. The app sends {@code force=false}
     * when it opens: logins read in the last few minutes are skipped, and no new accounts are added.
     */
    @PostMapping("/sync")
    public NetWorthResponse syncLinked(@RequestParam(defaultValue = "true") boolean force, Authentication auth) {
        return assets.syncLinked(force, auth.getName());
    }

    /** Upload your own photo of a home or car (JPEG, PNG or WebP, up to 1.5 MB). */
    @PostMapping(value = "/{id}/image", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public AssetResponse uploadPhoto(@PathVariable Long id, @RequestParam("image") org.springframework.web.multipart.MultipartFile image,
                                     Authentication auth) throws java.io.IOException {
        return assets.uploadPhoto(id, image.getBytes(), auth.getName());
    }

    /** Your own asset's photo. */
    @GetMapping("/{id}/image")
    public org.springframework.http.ResponseEntity<byte[]> photo(@PathVariable Long id, Authentication auth) {
        AssetPhoto img = assets.ownPhoto(id, auth.getName());
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(img.getContentType()))
                .cacheControl(org.springframework.http.CacheControl.noCache().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(img.getData());
    }

    @DeleteMapping("/{id}/image")
    public AssetResponse removePhoto(@PathVariable Long id, Authentication auth) {
        return assets.removePhoto(id, auth.getName());
    }

    /** Finds a photo of the car from its year, model and color. */
    @PostMapping("/{id}/photo")
    public AssetResponse findCarPhoto(@PathVariable Long id, Authentication auth) {
        return assets.findCarPhoto(id, auth.getName());
    }

    /** "Re-evaluate my house": a fresh estimate of the home's value from its address. */
    @PostMapping("/{id}/revalue")
    public RevalueResponse revalue(@PathVariable Long id, Authentication auth) {
        return assets.revalue(id, auth.getName());
    }
}
