package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Asset;
import com.servicedesk.core.domain.entity.User;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.dto.AssetDtos.AssetRequest;
import com.servicedesk.core.dto.AssetDtos.AssetResponse;
import com.servicedesk.core.exception.ConflictException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.AssetRepository;
import com.servicedesk.core.repository.UserRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class AssetService {

    private final AssetRepository assetRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AssetService(AssetRepository assetRepository, UserRepository userRepository, Clock clock) {
        this.assetRepository = assetRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AssetResponse> listForUser(CustomUserDetails principal) {
        List<Asset> assets = (principal.getRole() == Role.SOLICITANTE)
                ? assetRepository.findAvailableForUser(principal.getId())
                : assetRepository.findAllWithOwner();
        return assets.stream().map(this::toResponse).toList();
    }

    @Transactional
    public AssetResponse create(AssetRequest request) {
        String tag = request.assetTag().trim().toUpperCase();
        String host = request.hostname().trim().toUpperCase();

        if (assetRepository.existsByAssetTagIgnoreCase(tag)) {
            throw new ConflictException("Já existe um ativo cadastrado com o patrimônio: " + tag);
        }
        if (assetRepository.existsByHostnameIgnoreCase(host)) {
            throw new ConflictException("Já existe um ativo cadastrado com o hostname: " + host);
        }

        Asset asset = new Asset();
        asset.setAssetTag(tag);
        asset.setHostname(host);
        asset.setAssetType(request.assetType());
        asset.setModel(request.model());
        asset.setStatus(request.status());
        asset.setOwner(resolveOwner(request.ownerId()));
        asset.setCreatedAt(LocalDateTime.now(clock));

        return toResponse(assetRepository.save(asset));
    }

    @Transactional
    public AssetResponse update(Long id, AssetRequest request) {
        Asset asset = assetRepository.findByIdWithOwner(id)
                .orElseThrow(() -> new ResourceNotFoundException("Ativo de TI não encontrado com ID: " + id));

        String tag = request.assetTag().trim().toUpperCase();
        String host = request.hostname().trim().toUpperCase();

        if (!asset.getAssetTag().equalsIgnoreCase(tag) && assetRepository.existsByAssetTagIgnoreCase(tag)) {
            throw new ConflictException("Já existe outro ativo com o patrimônio: " + tag);
        }
        if (!asset.getHostname().equalsIgnoreCase(host) && assetRepository.existsByHostnameIgnoreCase(host)) {
            throw new ConflictException("Já existe outro ativo com o hostname: " + host);
        }

        asset.setAssetTag(tag);
        asset.setHostname(host);
        asset.setAssetType(request.assetType());
        asset.setModel(request.model());
        asset.setStatus(request.status());
        asset.setOwner(resolveOwner(request.ownerId()));

        return toResponse(assetRepository.save(asset));
    }

    private User resolveOwner(Long ownerId) {
        if (ownerId == null) {
            return null;
        }
        return userRepository.findById(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Responsável pelo ativo não encontrado: " + ownerId));
    }

    private AssetResponse toResponse(Asset a) {
        User owner = a.getOwner();
        return new AssetResponse(
                a.getId(),
                a.getAssetTag(),
                a.getHostname(),
                a.getAssetType(),
                a.getModel(),
                owner != null ? owner.getId() : null,
                owner != null ? owner.getName() : null,
                a.getStatus(),
                a.getCreatedAt()
        );
    }
}
