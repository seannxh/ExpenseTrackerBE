package com.springboot.api.expensetracker.profile;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/crypto")
public class CryptoController {

    private final CryptoPriceService prices;

    public CryptoController(CryptoPriceService prices) {
        this.prices = prices;
    }

    /** Coins to pick from when adding a holding. */
    @GetMapping("/search")
    public List<CryptoPriceService.Coin> search(@RequestParam("q") String query) {
        return prices.search(query);
    }
}
