package com.financialos.finance;

import com.financialos.finance.FinancialSnapshotService.Reconciliation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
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
@RequestMapping("/api/households/{householdId}/accounts/{accountId}/snapshots")
public class FinancialSnapshotController {
    private final FinancialCoreAccess access;
    private final FinancialSnapshotService snapshots;

    public FinancialSnapshotController(FinancialCoreAccess access, FinancialSnapshotService snapshots) {
        this.access = access; this.snapshots = snapshots;
    }
    @GetMapping
    public List<SnapshotResponse> history(@PathVariable UUID householdId, @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return snapshots.history(householdId, accountId).stream().map(SnapshotResponse::from).toList();
    }
    @PostMapping
    public SnapshotResponse create(@PathVariable UUID householdId, @PathVariable UUID accountId,
            @AuthenticationPrincipal UserDetails principal, @Valid @RequestBody SnapshotRequest request) {
        var actor = access.requireMember(householdId, principal.getUsername(), true);
        return SnapshotResponse.from(snapshots.createManual(householdId, accountId, actor,
                request.observedAt(), request.reportedBalance()));
    }
    @GetMapping("/{snapshotId}/reconciliation")
    public ReconciliationResponse reconcile(@PathVariable UUID householdId, @PathVariable UUID accountId,
            @PathVariable UUID snapshotId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        FinancialSnapshotService.Reconciliation result = snapshots.reconcile(householdId, snapshotId);
        if (!result.snapshot().getAccount().getId().equals(accountId)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        }
        return ReconciliationResponse.from(result);
    }
    public record SnapshotRequest(@NotNull Instant observedAt, @NotNull BigDecimal reportedBalance) {}
    public record SnapshotResponse(UUID id, UUID accountId, Instant observedAt, BigDecimal reportedBalance,
            SnapshotSource source, UUID importBatchId, Instant createdAt) {
        static SnapshotResponse from(FinancialSnapshot s) {
            return new SnapshotResponse(s.getId(), s.getAccount().getId(), s.getObservedAt(), s.getReportedBalance(),
                    s.getSource(), s.getImportBatch() == null ? null : s.getImportBatch().getId(), s.getCreatedAt());
        }
    }
    public record ReconciliationResponse(SnapshotResponse snapshot, java.time.LocalDate asOfDate,
            BigDecimal calculatedBalance, BigDecimal difference, BigDecimal absoluteDifference, String explanation) {
        static ReconciliationResponse from(Reconciliation r) {
            return new ReconciliationResponse(SnapshotResponse.from(r.snapshot()), r.asOfDate(),
                    r.calculatedBalance(), r.difference(), r.absoluteDifference(), r.explanation());
        }
    }
}
