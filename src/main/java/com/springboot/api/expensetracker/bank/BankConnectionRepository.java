package com.springboot.api.expensetracker.bank;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BankConnectionRepository extends JpaRepository<BankConnection, Long> {
    List<BankConnection> findByUserIdOrderById(Long userId);

    Optional<BankConnection> findByIdAndUserId(Long id, Long userId);

    // Plain SQL, because Hibernate 7 writes "for update of <alias>" and TiDB, the hosted database, reads the alias as a table.
    @Query(value = "select * from bank_connections where id = :id for update", nativeQuery = true)
    Optional<BankConnection> lockById(Long id);

    // Purchases and balances are read at the same moment when the app opens. These touch only their own columns, so
    // neither can put back an old copy of what the other just saved.

    @Modifying
    @Transactional
    @Query("update BankConnection c set c.balancesAt = :at, c.needsLogin = false where c.id = :id")
    void balancesRead(Long id, Instant at);

    @Modifying
    @Transactional
    @Query("update BankConnection c set c.needsLogin = true where c.id = :id")
    void askForLogin(Long id);

    List<BankConnection> findByIdGreaterThanOrderById(Long id, Limit limit);

    @Modifying
    @Transactional
    @Query("update BankConnection c set c.encryptedAccessToken = :now where c.id = :id and c.encryptedAccessToken = :before")
    int reseal(Long id, String before, String now);
}
