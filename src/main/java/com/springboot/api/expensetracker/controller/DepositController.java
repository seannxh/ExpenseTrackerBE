package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.DepositDto;
import com.springboot.api.expensetracker.service.DepositService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.List;

/** Money received: pay, deposits and interest. */
@RestController
@RequestMapping("/api/deposits")
public class DepositController {

    private final DepositService deposits;

    public DepositController(DepositService deposits) {
        this.deposits = deposits;
    }

    @GetMapping
    public List<DepositDto> list(Authentication auth) {
        return deposits.list(auth.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DepositDto create(@Valid @RequestBody DepositDto request, Authentication auth) {
        return deposits.create(request, auth.getName());
    }

    @PutMapping("/{id}")
    public DepositDto update(@PathVariable Long id, @Valid @RequestBody DepositDto request, Authentication auth) {
        return deposits.update(id, request, auth.getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, Authentication auth) {
        deposits.delete(id, auth.getName());
    }
}
