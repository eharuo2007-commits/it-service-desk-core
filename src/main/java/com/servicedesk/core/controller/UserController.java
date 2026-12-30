package com.servicedesk.core.controller;

import com.servicedesk.core.dto.UserDtos.CreateUserRequest;
import com.servicedesk.core.dto.UserDtos.UpdateUserRequest;
import com.servicedesk.core.dto.UserDtos.UserResponse;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@Tag(name = "2. Usuários", description = "Gestão de usuários corporativos e vínculos com filas (ADMIN)")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @Operation(summary = "Lista todos os usuários cadastrados (ADMIN)")
    public ResponseEntity<List<UserResponse>> listAll() {
        return ResponseEntity.ok(userService.listAll());
    }

    @GetMapping("/technicians")
    @Operation(summary = "Lista técnicos ativos para atribuição de chamados (ADMIN e TECNICO)")
    public ResponseEntity<List<UserResponse>> listActiveTechnicians() {
        return ResponseEntity.ok(userService.listActiveTechnicians());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Busca detalhes de um usuário pelo ID (ADMIN)")
    public ResponseEntity<UserResponse> findById(@PathVariable Long id) {
        return ResponseEntity.ok(userService.findById(id));
    }

    @PostMapping
    @Operation(summary = "Cria novo usuário corporativo com hash BCrypt (ADMIN)")
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.create(request));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualiza dados, perfil, status e filas de atendimento de um usuário (ADMIN)")
    public ResponseEntity<UserResponse> update(@PathVariable Long id,
                                               @Valid @RequestBody UpdateUserRequest request,
                                               @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(userService.update(id, request, principal));
    }
}
