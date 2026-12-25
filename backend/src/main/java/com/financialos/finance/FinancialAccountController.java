package com.financialos.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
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
@RequestMapping("/api/households/{householdId}/accounts")
public class FinancialAccountController {
    private final FinancialCoreAccess access;
    private final FinancialCoreService core;

    public FinancialAccountController(FinancialCoreAccess access, FinancialCoreService core) {
        this.access = access;
        this.core = core;
    }

    @GetMapping
    public List<AccountResponse> list(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return core.accounts(householdId).stream().map(this::response).toList();
    }

    @GetMapping("/{accountId}")
    public AccountResponse get(@PathVariable UUID householdId, @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return response(core.accountForHousehold(householdId, accountId));
    }

    @PostMapping
    public AccountResponse create(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody AccountRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        FinancialAccount account = core.createAccount(householdId, request.type(), request.institutionName(),
                request.institutionCode(), request.customName(), request.currency(), request.openingBalance(), request.openedOn());
        return response(account);
    }

    private AccountResponse response(FinancialAccount account) {
        return new AccountResponse(account.getId(), account.getType(), account.getInstitutionName(),
                account.getInstitutionCode(), account.getCustomName(), account.getCurrency(), account.getOpeningBalance(),
                core.calculatedBalance(account), account.getOpenedOn(), account.getStatus());
    }

    public record AccountRequest(@NotNull FinancialAccountType type, @Size(max = 160) String institutionName,
            @Size(max = 100) String institutionCode, @NotBlank @Size(max = 120) String customName,
            @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency,
            @NotNull @Digits(integer = 15, fraction = 4) BigDecimal openingBalance, LocalDate openedOn) {}

    public record AccountResponse(UUID id, FinancialAccountType type, String institutionName, String institutionCode,
            String customName, String currency, BigDecimal openingBalance, BigDecimal calculatedBalance,
            LocalDate openedOn, FinancialAccountStatus status) {}
}
