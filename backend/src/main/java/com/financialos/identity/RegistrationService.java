package com.financialos.identity;

import com.financialos.household.Household;
import com.financialos.household.HouseholdMember;
import com.financialos.household.HouseholdMemberRepository;
import com.financialos.household.HouseholdRepository;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
    private final UserRepository users;
    private final HouseholdRepository households;
    private final HouseholdMemberRepository members;
    private final PasswordEncoder passwordEncoder;

    public RegistrationService(UserRepository users, HouseholdRepository households,
            HouseholdMemberRepository members, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.households = households;
        this.members = members;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User register(String email, String password, String householdName) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException();
        }
        User user = users.save(new User(normalizedEmail, passwordEncoder.encode(password)));
        Household household = households.save(new Household(householdName.trim()));
        members.save(new HouseholdMember(household, user, "OWNER"));
        return user;
    }

    @Transactional(readOnly = true)
    public User findUser(String email) {
        return users.findByEmail(email).orElseThrow();
    }
}
