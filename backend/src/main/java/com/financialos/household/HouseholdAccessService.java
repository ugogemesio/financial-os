package com.financialos.household;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdAccessService {
    private final HouseholdMemberRepository members;

    public HouseholdAccessService(HouseholdMemberRepository members) {
        this.members = members;
    }

    @Transactional(readOnly = true)
    public List<HouseholdMember> listFor(UUID userId) {
        return members.findAllByUserIdAndStatus(userId, "ACTIVE");
    }

    @Transactional(readOnly = true)
    public HouseholdMember requireMembership(UUID householdId, UUID userId) {
        return members.findByHouseholdIdAndUserIdAndStatus(householdId, userId, "ACTIVE")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
