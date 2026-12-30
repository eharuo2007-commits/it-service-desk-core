package com.servicedesk.core.service;

import com.servicedesk.core.domain.entity.Category;
import com.servicedesk.core.domain.enums.Role;
import com.servicedesk.core.dto.CategoryDtos.CategoryRequest;
import com.servicedesk.core.dto.CategoryDtos.CategoryResponse;
import com.servicedesk.core.exception.BusinessRuleException;
import com.servicedesk.core.exception.ConflictException;
import com.servicedesk.core.exception.ResourceNotFoundException;
import com.servicedesk.core.repository.CategoryRepository;
import com.servicedesk.core.security.CustomUserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final Clock clock;

    public CategoryService(CategoryRepository categoryRepository, Clock clock) {
        this.categoryRepository = categoryRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> list(boolean includeInactive, CustomUserDetails principal) {
        boolean showAll = includeInactive && principal.getRole() == Role.ADMIN;
        List<Category> list = showAll
                ? categoryRepository.findAllByOrderByNameAsc()
                : categoryRepository.findByActiveTrueOrderByNameAsc();
        return list.stream().map(this::toResponse).toList();
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        validateSlaPolicy(request);
        String name = request.name().trim();
        String queueCode = request.queueCode().trim().toUpperCase();

        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("Já existe uma categoria com o nome: " + name);
        }
        if (categoryRepository.existsByQueueCodeIgnoreCase(queueCode)) {
            throw new ConflictException("Já existe uma fila com o código: " + queueCode);
        }

        Category category = new Category();
        category.setName(name);
        category.setDescription(request.description());
        category.setQueueCode(queueCode);
        category.setSlaFirstResponseHours(request.slaFirstResponseHours());
        category.setSlaResolutionHours(request.slaResolutionHours());
        category.setActive(request.active() == null || request.active());
        category.setCreatedAt(LocalDateTime.now(clock));

        return toResponse(categoryRepository.save(category));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        validateSlaPolicy(request);
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Categoria não encontrada com ID: " + id));

        String newName = request.name().trim();
        String newCode = request.queueCode().trim().toUpperCase();

        if (!category.getName().equalsIgnoreCase(newName) && categoryRepository.existsByNameIgnoreCase(newName)) {
            throw new ConflictException("Já existe outra categoria com o nome: " + newName);
        }
        if (!category.getQueueCode().equalsIgnoreCase(newCode) && categoryRepository.existsByQueueCodeIgnoreCase(newCode)) {
            throw new ConflictException("Já existe outra fila com o código: " + newCode);
        }

        category.setName(newName);
        category.setDescription(request.description());
        category.setQueueCode(newCode);
        category.setSlaFirstResponseHours(request.slaFirstResponseHours());
        category.setSlaResolutionHours(request.slaResolutionHours());
        if (request.active() != null) {
            category.setActive(request.active());
        }

        return toResponse(categoryRepository.save(category));
    }

    private void validateSlaPolicy(CategoryRequest request) {
        if (request.slaResolutionHours() < request.slaFirstResponseHours()) {
            throw new BusinessRuleException(
                    "O SLA de resolução deve ser maior ou igual ao SLA de primeira resposta."
            );
        }
    }

    private CategoryResponse toResponse(Category c) {
        return new CategoryResponse(
                c.getId(),
                c.getName(),
                c.getDescription(),
                c.getQueueCode(),
                c.getSlaFirstResponseHours(),
                c.getSlaResolutionHours(),
                c.isActive(),
                c.getCreatedAt()
        );
    }
}
