package com.springboot.api.expensetracker.profile;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByUserIdOrderByCreatedAtAscIdAsc(Long userId);

    @org.springframework.data.jpa.repository.Query("select distinct a.userId from Asset a")
    List<Long> findUserIdsWithAssets();

    Optional<Asset> findByIdAndUserId(Long id, Long userId);
}
