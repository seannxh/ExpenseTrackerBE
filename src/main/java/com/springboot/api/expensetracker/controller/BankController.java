package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.bank.BankService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** Bank connections. Access tokens never leave the server. */
@RestController
@RequestMapping("/api/bank")
public class BankController {

    public record ConnectRequest(
            @NotBlank(message = "Public token is required") @Size(max = 300) String publicToken,
            @NotBlank(message = "Bank is required") @Size(max = 100) String institutionId,
            @NotBlank(message = "Bank name is required") @Size(max = 200) String institutionName,
            Boolean investments) {
    }

    private final BankService bankService;

    public BankController(BankService bankService) {
        this.bankService = bankService;
    }

    @GetMapping
    public BankService.Status status(Authentication authentication) {
        return bankService.status(authentication.getName());
    }

    /** With {@code connectionId}, the token repairs that connection instead of adding a bank. */
    @PostMapping("/link-token")
    public Map<String, String> linkToken(@RequestParam(required = false) Long connectionId,
                                         @RequestParam(defaultValue = "false") boolean investments,
                                         Authentication authentication) {
        return Map.of("linkToken", bankService.linkToken(connectionId, investments, authentication.getName()));
    }

    @PostMapping("/connect")
    public BankService.Status connect(@Valid @RequestBody ConnectRequest request, Authentication authentication) {
        return bankService.connect(request.publicToken(), request.institutionId(), request.institutionName(),
                Boolean.TRUE.equals(request.investments()), authentication.getName());
    }

    @PostMapping("/sync")
    public BankService.SyncResult sync(@RequestParam(defaultValue = "false") boolean force, Authentication authentication) {
        return bankService.sync(force, authentication.getName());
    }

    @DeleteMapping("/{id}")
    public BankService.Status disconnect(@PathVariable Long id, Authentication authentication) {
        return bankService.disconnect(id, authentication.getName());
    }
}
