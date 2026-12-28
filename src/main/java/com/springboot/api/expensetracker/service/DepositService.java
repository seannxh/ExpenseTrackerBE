package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.DepositDto;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Deposit;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.DepositRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@Transactional
public class DepositService {

    private final DepositRepository deposits;
    private final UserRepository users;

    public DepositService(DepositRepository deposits, UserRepository users) {
        this.deposits = deposits;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<DepositDto> list(String email) {
        return deposits.findByUserIdOrderByDateDescIdDesc(userId(email)).stream().map(DepositDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<DepositDto> between(LocalDate start, LocalDate end, String email) {
        return deposits.findByUserIdAndDateBetweenOrderByDateDescIdDesc(userId(email),
                start == null ? LocalDate.of(1900, 1, 1) : start, end == null ? LocalDate.of(9999, 12, 31) : end)
                .stream().map(DepositDto::from).toList();
    }

    public DepositDto create(DepositDto request, String email) {
        Deposit d = new Deposit();
        d.setUserId(userId(email));
        return save(d, request);
    }

    public DepositDto update(Long id, DepositDto request, String email) {
        return save(owned(id, email), request);
    }

    public void delete(Long id, String email) {
        deposits.delete(owned(id, email));
    }

    private DepositDto save(Deposit d, DepositDto request) {
        d.setTitle(request.title().trim());
        d.setAmount(request.amount());
        d.setKind(request.kind());
        d.setDate(request.date());
        return DepositDto.from(deposits.save(d));
    }

    private Deposit owned(Long id, String email) {
        return deposits.findByIdAndUserId(id, userId(email)).orElseThrow(() -> ApiException.notFound("Not found"));
    }

    private Long userId(String email) {
        return users.findByEmailIgnoreCase(email).map(UserModel::getId)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
