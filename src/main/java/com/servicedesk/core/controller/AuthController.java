package com.servicedesk.core.controller;

import com.servicedesk.core.dto.AuthDtos.AuthenticatedUserResponse;
import com.servicedesk.core.dto.AuthDtos.LoginRequest;
import com.servicedesk.core.dto.AuthDtos.LoginResponse;
import com.servicedesk.core.security.CustomUserDetails;
import com.servicedesk.core.security.JwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "1. Autenticação", description = "Login JWT e identificação do perfil autenticado")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;

    public AuthController(AuthenticationManager authenticationManager, JwtService jwtService) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    @Operation(summary = "Autentica usuário corporativo e emite token JWT Bearer")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.email().trim(), request.password())
        );
        CustomUserDetails principal = (CustomUserDetails) authentication.getPrincipal();
        String token = jwtService.generateToken(principal);

        AuthenticatedUserResponse userDto = new AuthenticatedUserResponse(
                principal.getId(),
                principal.getName(),
                principal.getEmail(),
                principal.getDepartment(),
                principal.getRole(),
                principal.getAssignedQueueIds()
        );
        return ResponseEntity.ok(new LoginResponse(token, "Bearer", jwtService.getExpirationSeconds(), userDto));
    }

    @GetMapping("/me")
    @Operation(summary = "Retorna os dados e o perfil RBAC do usuário autenticado")
    public ResponseEntity<AuthenticatedUserResponse> me(@AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(new AuthenticatedUserResponse(
                principal.getId(),
                principal.getName(),
                principal.getEmail(),
                principal.getDepartment(),
                principal.getRole(),
                principal.getAssignedQueueIds()
        ));
    }
}
