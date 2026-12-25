package com.financialos.household;

import com.financialos.identity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "household_member", uniqueConstraints = @UniqueConstraint(name = "uq_household_member", columnNames = {"household_id", "user_id"}))
public class HouseholdMember {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 24)
    private String role;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected HouseholdMember() {}

    public HouseholdMember(Household household, User user, String role) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.user = user;
        this.role = role;
        this.status = "ACTIVE";
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public User getUser() { return user; }
    public String getRole() { return role; }
    public String getStatus() { return status; }
}
