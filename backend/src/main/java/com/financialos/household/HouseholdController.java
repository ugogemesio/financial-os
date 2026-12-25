package com.financialos.household;

import com.financialos.identity.User;
import com.financialos.identity.UserRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/households")
public class HouseholdController {
    private final UserRepository users;
    private final HouseholdAccessService access;

    public HouseholdController(UserRepository users, HouseholdAccessService access) {
        this.users = users;
        this.access = access;
    }

    @GetMapping
    public List<HouseholdResponse> list(@AuthenticationPrincipal UserDetails principal) {
        User user = user(principal);
        return access.listFor(user.getId()).stream().map(HouseholdResponse::from).toList();
    }

    @GetMapping("/{householdId}")
    public HouseholdResponse get(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        return HouseholdResponse.from(access.requireMembership(householdId, user(principal).getId()));
    }

    private User user(UserDetails principal) {
        return users.findByEmail(principal.getUsername()).orElseThrow();
    }

    public record HouseholdResponse(UUID id, String name, String currency, String role) {
        static HouseholdResponse from(HouseholdMember member) {
            return new HouseholdResponse(member.getHousehold().getId(), member.getHousehold().getName(),
                    member.getHousehold().getDefaultCurrency(), member.getRole());
        }
    }
}
