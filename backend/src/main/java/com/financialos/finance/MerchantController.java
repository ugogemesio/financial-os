package com.financialos.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
@RequestMapping("/api/households/{householdId}/merchants")
public class MerchantController {
    private final FinancialCoreAccess access;
    private final FinancialCoreService core;

    public MerchantController(FinancialCoreAccess access, FinancialCoreService core) {
        this.access = access;
        this.core = core;
    }

    @GetMapping
    public List<MerchantResponse> list(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return core.merchants(householdId).stream().map(MerchantResponse::from).toList();
    }

    @PostMapping
    public MerchantResponse create(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody MerchantRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        return MerchantResponse.from(core.createMerchant(householdId, request.name()));
    }

    public record MerchantRequest(@NotBlank @Size(max = 160) String name) {}
    public record MerchantResponse(UUID id, String name) {
        static MerchantResponse from(Merchant merchant) { return new MerchantResponse(merchant.getId(), merchant.getName()); }
    }
}
