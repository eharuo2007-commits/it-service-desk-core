package com.servicedesk.core.controller;

import com.servicedesk.core.dto.AssetDtos.AssetRequest;
import com.servicedesk.core.dto.AssetDtos.AssetResponse;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.AssetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/assets")
@Tag(name = "4. Ativos de TI", description = "Inventário enxuto de equipamentos (notebooks, monitores, impressoras)")
public class AssetController {

    private final AssetService assetService;

    public AssetController(AssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping
    @Operation(summary = "Lista ativos de TI disponíveis (filtrados automaticamente para SOLICITANTE)")
    public ResponseEntity<List<AssetResponse>> list(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(assetService.listForUser(principal));
    }

    @PostMapping
    @Operation(summary = "Cadastra novo ativo de TI no inventário (ADMIN e TECNICO)")
    public ResponseEntity<AssetResponse> create(@Valid @RequestBody AssetRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(assetService.create(request));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualiza cadastro ou responsável de um ativo de TI (ADMIN e TECNICO)")
    public ResponseEntity<AssetResponse> update(@PathVariable Long id,
                                                @Valid @RequestBody AssetRequest request) {
        return ResponseEntity.ok(assetService.update(id, request));
    }
}
