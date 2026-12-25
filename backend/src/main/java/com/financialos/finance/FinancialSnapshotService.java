package com.financialos.finance;

import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import com.financialos.importing.ImportBatch;
import com.financialos.importing.ImportFormat;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinancialSnapshotService {
    private final FinancialSnapshotRepository snapshots;
    private final FinancialAccountRepository accounts;
    private final HouseholdRepository households;

    public FinancialSnapshotService(FinancialSnapshotRepository snapshots,
            FinancialAccountRepository accounts, HouseholdRepository households) {
        this.snapshots = snapshots; this.accounts = accounts; this.households = households;
    }

    @Transactional
    public FinancialSnapshot createManual(UUID householdId, UUID accountId, User actor,
            Instant observedAt, BigDecimal reportedBalance) {
        FinancialAccount account = requireAccount(householdId, accountId);
        validateSnapshot(observedAt, reportedBalance);
        return createIfAbsent(householdId, account, observedAt, reportedBalance,
                SnapshotSource.MANUAL, null, actor);
    }

    @Transactional
    public FinancialSnapshot createFromImport(ImportBatch batch) {
        if (batch.getFormat() != ImportFormat.OFX || batch.getSnapshotBalance() == null
                || batch.getSnapshotObservedAt() == null) return null;
        validateSnapshot(batch.getSnapshotObservedAt(), batch.getSnapshotBalance());
        return createIfAbsent(batch.getHousehold().getId(), batch.getAccount(),
                batch.getSnapshotObservedAt(), batch.getSnapshotBalance(), SnapshotSource.OFX, batch, null);
    }

    @Transactional(readOnly = true)
    public List<FinancialSnapshot> history(UUID householdId, UUID accountId) {
        requireAccount(householdId, accountId);
        return snapshots.findAllByHouseholdIdAndAccountIdOrderByObservedAtDesc(householdId, accountId);
    }

    @Transactional(readOnly = true)
    public Reconciliation reconcile(UUID householdId, UUID snapshotId) {
        FinancialSnapshot snapshot = snapshots.findByHouseholdIdAndId(householdId, snapshotId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        FinancialAccount account = snapshot.getAccount();
        LocalDate asOfDate = snapshot.getObservedAt().atZone(ZoneOffset.UTC).toLocalDate();
        if (account.getOpenedOn() != null && asOfDate.isBefore(account.getOpenedOn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Snapshot predates the account opening date; calculated balance is not defined");
        }
        BigDecimal posted = accounts.sumPostedBalanceDeltasThroughDate(householdId, account.getId(), asOfDate);
        BigDecimal calculated = account.getOpeningBalance().add(posted == null ? BigDecimal.ZERO : posted);
        BigDecimal difference = snapshot.getReportedBalance().subtract(calculated);
        String explanation;
        if (difference.signum() == 0) {
            explanation = "Saldo informado coincide com o saldo inicial mais os postings POSTED até " + asOfDate + ".";
        } else if (difference.signum() > 0) {
            explanation = "Saldo informado excede o saldo calculado em " + difference.toPlainString()
                    + "; pode haver lançamento ausente ou saldo de origem divergente.";
        } else {
            explanation = "Saldo informado está abaixo do saldo calculado em " + difference.abs().toPlainString()
                    + "; pode haver lançamento duplicado ou saldo de origem divergente.";
        }
        return new Reconciliation(snapshot, asOfDate, calculated, difference, difference.abs(), explanation);
    }

    private FinancialSnapshot createIfAbsent(UUID householdId, FinancialAccount account, Instant observedAt,
            BigDecimal balance, SnapshotSource source, ImportBatch batch, User actor) {
        return snapshots.findFirstByHouseholdIdAndAccountIdAndObservedAtAndSourceAndReportedBalance(
                        householdId, account.getId(), observedAt, source, balance)
                .orElseGet(() -> snapshots.save(new FinancialSnapshot(
                        households.getReferenceById(householdId), account, observedAt, balance, source, batch, actor)));
    }

    private FinancialAccount requireAccount(UUID householdId, UUID accountId) {
        return accounts.findByHouseholdIdAndId(householdId, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private void validateSnapshot(Instant observedAt, BigDecimal balance) {
        if (observedAt == null || balance == null || balance.scale() > 4 || balance.precision() > 19
                || (long) balance.precision() - balance.scale() > 15) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Snapshot requires a NUMERIC(19,4) balance and observation time");
        }
    }

    public record Reconciliation(FinancialSnapshot snapshot, LocalDate asOfDate, BigDecimal calculatedBalance,
            BigDecimal difference, BigDecimal absoluteDifference, String explanation) {}
}
