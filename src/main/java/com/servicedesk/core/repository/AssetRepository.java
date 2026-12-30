package com.servicedesk.core.repository;

import com.servicedesk.core.domain.entity.Asset;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AssetRepository extends JpaRepository<Asset, Long> {

    boolean existsByAssetTagIgnoreCase(String assetTag);

    boolean existsByHostnameIgnoreCase(String hostname);

    @Query("SELECT a FROM Asset a LEFT JOIN FETCH a.owner ORDER BY a.assetTag ASC")
    List<Asset> findAllWithOwner();

    @Query("SELECT a FROM Asset a LEFT JOIN FETCH a.owner WHERE a.owner.id = :ownerId OR a.owner IS NULL ORDER BY a.assetTag ASC")
    List<Asset> findAvailableForUser(@Param("ownerId") Long ownerId);

    @Query("SELECT a FROM Asset a LEFT JOIN FETCH a.owner WHERE a.id = :id")
    Optional<Asset> findByIdWithOwner(@Param("id") Long id);
}
