package com.springboot.api.expensetracker.profile;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProfileImageRepository extends JpaRepository<ProfileImage, Long> {

    Optional<ProfileImage> findByUserIdAndKind(Long userId, ProfileImage.Kind kind);

    boolean existsByUserIdAndKind(Long userId, ProfileImage.Kind kind);
}
