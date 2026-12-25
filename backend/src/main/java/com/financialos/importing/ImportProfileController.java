package com.financialos.importing;

import com.financialos.finance.FinancialCoreAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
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
@RequestMapping("/api/households/{householdId}/import-profiles")
public class ImportProfileController {
    private final FinancialCoreAccess access;
    private final ImportProfileService profiles;

    public ImportProfileController(FinancialCoreAccess access, ImportProfileService profiles) {
        this.access = access;
        this.profiles = profiles;
    }

    @GetMapping
    public List<ProfileResponse> list(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return profiles.list(householdId).stream().map(ProfileResponse::from).toList();
    }

    @PostMapping
    public ProfileResponse create(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody ProfileRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        return ProfileResponse.from(profiles.create(householdId, request.accountId(), request.name(),
                request.delimiter(), request.decimalSeparator(), request.groupingSeparator(), request.dateFormat(),
                request.signConvention(), request.columnMapping()));
    }

    public record ProfileRequest(@NotBlank @Size(max = 120) String name, UUID accountId,
            @NotBlank @Size(min = 1, max = 1) String delimiter,
            @NotBlank @Size(min = 1, max = 1) String decimalSeparator,
            @Size(min = 1, max = 1) String groupingSeparator,
            @NotBlank @Size(max = 64) String dateFormat,
            @NotNull CsvSignConvention signConvention,
            @NotEmpty Map<String, String> columnMapping) {}

    public record ProfileResponse(UUID id, UUID accountId, String name, String delimiter,
            String decimalSeparator, String groupingSeparator, String dateFormat,
            CsvSignConvention signConvention, Map<String, String> columnMapping) {
        static ProfileResponse from(ImportProfile profile) {
            return new ProfileResponse(profile.getId(), profile.getAccount() == null ? null : profile.getAccount().getId(),
                    profile.getName(), profile.getDelimiter(), profile.getDecimalSeparator(), profile.getGroupingSeparator(),
                    profile.getDateFormat(), profile.getSignConvention(), profile.getColumnMapping());
        }
    }
}
