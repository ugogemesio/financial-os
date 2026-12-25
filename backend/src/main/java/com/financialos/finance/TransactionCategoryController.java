package com.financialos.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/households/{householdId}/categories")
public class TransactionCategoryController {
    private final FinancialCoreAccess access;
    private final FinancialCoreService core;

    public TransactionCategoryController(FinancialCoreAccess access, FinancialCoreService core) {
        this.access = access;
        this.core = core;
    }

    @GetMapping
    public List<CategoryResponse> list(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return core.categories(householdId).stream().map(CategoryResponse::from).toList();
    }

    @PostMapping
    public CategoryResponse create(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody CategoryRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        return CategoryResponse.from(core.createCategory(householdId, request.name(), request.kind()));
    }

    public record CategoryRequest(@NotBlank @Size(max = 100) String name, @NotNull CategoryKind kind) {}
    public record CategoryResponse(UUID id, String name, CategoryKind kind) {
        static CategoryResponse from(TransactionCategory category) {
            return new CategoryResponse(category.getId(), category.getName(), category.getKind());
        }
    }
}
