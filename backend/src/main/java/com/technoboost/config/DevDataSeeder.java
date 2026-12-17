package com.technoboost.config;

import com.technoboost.entity.User;
import com.technoboost.enums.Role;
import com.technoboost.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Dev-only convenience: seeds an admin account plus one demonstration account
 * per role so the maker-checker flow can be shown. Never active in prod.
 */
@Slf4j
@Component
@Profile("dev")
@Order(10)
@RequiredArgsConstructor
public class DevDataSeeder implements CommandLineRunner {

    static final String ADMIN_EMAIL = "admin@technoboost.com";
    static final String DEMO_PASSWORD = "Demo@1234";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    private record Seed(String first, String last, String email, Role role, String password) {
    }

    @Override
    public void run(String... args) {
        List<Seed> seeds = List.of(
                new Seed("Admin", "User", ADMIN_EMAIL, Role.ROLE_ADMIN, "Admin@123"),
                new Seed("Esha", "Executive", "executive@technoboost.com", Role.ROLE_EXECUTIVE, DEMO_PASSWORD),
                new Seed("Arjun", "Analyst", "analyst@technoboost.com", Role.ROLE_ANALYST, DEMO_PASSWORD),
                new Seed("Sana", "Steward", "steward@technoboost.com", Role.ROLE_DATA_STEWARD, DEMO_PASSWORD),
                new Seed("Ravi", "Approver", "approver@technoboost.com", Role.ROLE_APPROVER, DEMO_PASSWORD),
                new Seed("Vik", "Viewer", "viewer@technoboost.com", Role.ROLE_USER, DEMO_PASSWORD));
        for (Seed s : seeds) {
            if (userRepository.existsByEmail(s.email())) continue;
            userRepository.save(User.builder()
                    .firstName(s.first())
                    .lastName(s.last())
                    .email(s.email())
                    .password(passwordEncoder.encode(s.password()))
                    .role(s.role())
                    .emailVerified(true)
                    .build());
            log.info("Seeded dev user {} ({})", s.email(), s.role());
        }
    }
}
