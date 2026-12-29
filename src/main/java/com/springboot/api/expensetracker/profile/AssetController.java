package com.springboot.api.expensetracker.profile;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assets")
public class AssetController {

    private final AssetService assets;

    public AssetController(AssetService assets) {
        this.assets = assets;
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

    /** Pulls in balances from linked banks, 401k, Roth IRA and brokerage accounts. */
    @PostMapping("/sync")
    public NetWorthResponse syncLinked(Authentication auth) {
        return assets.syncLinked(auth.getName());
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
