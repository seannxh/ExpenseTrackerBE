package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.UserModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<UserModel, Long> {
    Optional<UserModel> findByEmail(String email);

    // Case-insensitive so accounts created before email normalisation still resolve.
    Optional<UserModel> findByEmailIgnoreCase(String email);
}
