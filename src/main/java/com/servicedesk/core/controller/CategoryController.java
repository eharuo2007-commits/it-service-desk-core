package com.servicedesk.core.controller;

import com.servicedesk.core.dto.CategoryDtos.CategoryRequest;
import com.servicedesk.core.dto.CategoryDtos.CategoryResponse;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
@Tag(name = "3. Categorias e Filas", description = "Filas de atendimento de TI e políticas padrão de SLA")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    @Operation(summary = "Lista categorias/filas ativas (ou todas para ADMIN quando includeInactive=true)")
    public ResponseEntity<List<CategoryResponse>> list(
            @RequestParam(defaultValue = "false") boolean includeInactive,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(categoryService.list(includeInactive, principal));
    }

    @PostMapping
    @Operation(summary = "Cadastra nova categoria/fila de atendimento com SLA (ADMIN)")
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody CategoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(categoryService.create(request));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualiza categoria/fila e parâmetros de SLA (ADMIN)")
    public ResponseEntity<CategoryResponse> update(@PathVariable Long id,
                                                   @Valid @RequestBody CategoryRequest request) {
        return ResponseEntity.ok(categoryService.update(id, request));
    }
}
