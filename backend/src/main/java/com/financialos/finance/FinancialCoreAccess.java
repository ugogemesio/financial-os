package com.financialos.finance;

import com.financialos.household.HouseholdAccessService;
import com.financialos.household.HouseholdMember;
import com.financialos.identity.User;
import com.financialos.identity.UserRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinancialCoreAccess {
    private final UserRepository users;
    private final HouseholdAccessService households;

    public FinancialCoreAccess(UserRepository users, HouseholdAccessService households) {
        this.users = users;
        this.households = households;
    }

    @Transactional(readOnly = true)
    public User requireMember(UUID householdId, String email, boolean write) {
        User user = users.findByEmail(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        HouseholdMember member = households.requireMembership(householdId, user.getId());
        if (write && "VIEWER".equals(member.getRole())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return user;
    }
}
