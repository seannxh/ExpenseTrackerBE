package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.Deposit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface DepositRepository extends JpaRepository<Deposit, Long> {

    List<Deposit> findByUserIdOrderByDateDescIdDesc(Long userId);

    List<Deposit> findByUserIdAndDateBetweenOrderByDateDescIdDesc(Long userId, LocalDate start, LocalDate end);

    List<Deposit> findByUserIdAndBankTransactionIdIsNull(Long userId);

    Optional<Deposit> findByIdAndUserId(Long id, Long userId);

    Optional<Deposit> findByUserIdAndBankTransactionId(Long userId, String bankTransactionId);

    @Query("select d.bankTransactionId from Deposit d where d.userId = :userId and d.bankTransactionId is not null")
    Set<String> bankTransactionIds(@Param("userId") Long userId);

    @Transactional
    @Modifying
    @Query("delete from Deposit d where d.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
