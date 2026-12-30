package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Category;
import com.servicedesk.core.domain.entity.User;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.dto.UserDtos.CreateUserRequest;
import com.servicedesk.core.dto.UserDtos.UpdateUserRequest;
import com.servicedesk.core.dto.UserDtos.UserResponse;
import com.servicedesk.core.exception.BusinessRuleException;
import com.servicedesk.core.exception.ConflictException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.CategoryRepository;
import com.servicedesk.core.repository.UserRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserService(UserRepository userRepository,
                       CategoryRepository categoryRepository,
                       PasswordEncoder passwordEncoder,
                       Clock clock) {
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listAll() {
        return userRepository.findAllByOrderByNameAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listActiveTechnicians() {
        return userRepository.findByRoleAndActiveTrueOrderByNameAsc(Role.TECNICO).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserResponse findById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado com ID: " + id));
        return toResponse(user);
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("Já existe um usuário cadastrado com o e-mail corporativo: " + normalizedEmail);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        User user = new User();
        user.setName(request.name().trim());
        user.setEmail(normalizedEmail);
        user.setDepartment(request.department().trim());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(request.role());
        user.setActive(true);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        user.setAssignedQueues(resolveQueues(request.role(), request.assignedQueueIds()));

        return toResponse(userRepository.save(user));
    }

    @Transactional
    public UserResponse update(Long id, UpdateUserRequest request, CustomUserDetails currentAdmin) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado com ID: " + id));

        if (user.getId().equals(currentAdmin.getId()) && !Boolean.TRUE.equals(request.active())) {
            throw new BusinessRuleException("O administrador autenticado não pode desativar a própria conta.");
        }

        user.setName(request.name().trim());
        user.setDepartment(request.department().trim());
        user.setRole(request.role());
        user.setActive(request.active());
        if (request.newPassword() != null && !request.newPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        }
        if (request.assignedQueueIds() != null || request.role() != Role.TECNICO) {
            user.setAssignedQueues(resolveQueues(request.role(), request.assignedQueueIds()));
        }
        user.setUpdatedAt(LocalDateTime.now(clock));

        return toResponse(userRepository.save(user));
    }

    private Set<Category> resolveQueues(Role role, Set<Long> queueIds) {
        if (role != Role.TECNICO) {
            return new HashSet<>();
        }
        if (queueIds == null || queueIds.isEmpty()) {
            return new HashSet<>(categoryRepository.findByActiveTrueOrderByNameAsc());
        }
        List<Category> categories = categoryRepository.findAllById(queueIds);
        if (categories.size() != queueIds.size()) {
            throw new ResourceNotFoundException("Uma ou mais filas/categorias informadas não existem.");
        }
        return new HashSet<>(categories);
    }

    public UserResponse toResponse(User user) {
        Set<Long> queueIds = user.getAssignedQueues().stream()
                .map(Category::getId)
                .collect(Collectors.toSet());
        Set<String> queueNames = user.getAssignedQueues().stream()
                .map(Category::getName)
                .collect(Collectors.toSet());
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getDepartment(),
                user.getRole(),
                user.isActive(),
                queueIds,
                queueNames,
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
