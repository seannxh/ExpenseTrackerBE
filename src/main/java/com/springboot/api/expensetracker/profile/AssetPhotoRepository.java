package com.springboot.api.expensetracker.profile;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface AssetPhotoRepository extends JpaRepository<AssetPhoto, Long> {
    Optional<AssetPhoto> findByAssetId(Long assetId);

    @Transactional
    void deleteByAssetId(Long assetId);
}
