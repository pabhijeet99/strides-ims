package com.technoboost.controller;

import com.technoboost.dto.response.ApiResponse;
import com.technoboost.dto.response.UserResponse;
import com.technoboost.entity.User;
import com.technoboost.enums.Role;
import com.technoboost.exception.BadRequestException;
import com.technoboost.exception.ResourceNotFoundException;
import com.technoboost.repository.UserRepository;
import com.technoboost.system.DataScopeService;
import com.technoboost.system.HistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Tag(name = "Users and roles", description = "User creation, role assignment and row-level data scope (admin)")
@RestController
@RequestMapping("/api/v1/admin/access")
@PreAuthorize(Roles.ADMIN)
@RequiredArgsConstructor
public class AdminAccessController {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final DataScopeService scope;
    private final HistoryService history;

    public record CreateUser(@NotBlank String firstName, @NotBlank String lastName, @Email @NotBlank String email,
                             @com.technoboost.validation.StrongPassword String password, @NotBlank String role) {
    }

    public record RoleUpdate(@NotBlank String role, String reason) {
    }

    public record ScopeUpdate(List<Long> familyIds, String reason) {
    }

    @GetMapping("/roles")
    public ApiResponse<List<Map<String, String>>> roles() {
        return ApiResponse.success("OK", Arrays.stream(Role.values()).map(r -> Map.of("role", r.name(),
                "label", switch (r) {
                    case ROLE_USER -> "Viewer";
                    case ROLE_EXECUTIVE -> "Executive";
                    case ROLE_ANALYST -> "Market analyst";
                    case ROLE_DATA_STEWARD -> "Data steward";
                    case ROLE_APPROVER -> "Approver (QA)";
                    case ROLE_ADMIN -> "Administrator";
                })).toList());
    }

    @Operation(summary = "Create a user with a role (active, email verified by the administrator)")
    @Transactional
    @PostMapping("/users")
    public ApiResponse<UserResponse> create(@Valid @RequestBody CreateUser r) {
        String email = r.email().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) throw new BadRequestException("Email is already registered");
        User u = User.builder().firstName(r.firstName()).lastName(r.lastName()).email(email)
                .password(encoder.encode(r.password())).role(role(r.role())).emailVerified(true).build();
        u = users.save(u);
        history.record("USER", u.getId(), "CREATE", null, Map.of("email", email, "role", u.getRole().name()), null);
        return ApiResponse.success("User created", UserResponse.from(u));
    }

    @Transactional
    @PatchMapping("/users/{id}/role")
    public ApiResponse<UserResponse> role(@PathVariable Long id, @Valid @RequestBody RoleUpdate r) {
        User u = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User " + id + " not found"));
        if (u.getId().equals(com.technoboost.common.CurrentUser.id())) {
            throw new BadRequestException("You cannot change your own role");
        }
        Role before = u.getRole();
        u.setRole(role(r.role()));
        users.save(u);
        history.record("USER", id, "ROLE_CHANGE", Map.of("role", before.name()), Map.of("role", u.getRole().name()), r.reason());
        return ApiResponse.success("Role updated", UserResponse.from(u));
    }

    @GetMapping("/users/{id}/scope")
    public ApiResponse<Map<String, Object>> getScope(@PathVariable Long id) {
        Set<Long> s = scope.scopeOf(id);
        return ApiResponse.success("OK", Map.of("unrestricted", s == null, "familyIds", s == null ? List.of() : s));
    }

    @Operation(summary = "Restrict a user to product families (empty list = unrestricted)")
    @PutMapping("/users/{id}/scope")
    public ApiResponse<Void> setScope(@PathVariable Long id, @RequestBody ScopeUpdate r) {
        users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User " + id + " not found"));
        scope.setScope(id, r.familyIds() == null || r.familyIds().isEmpty() ? null : new HashSet<>(r.familyIds()));
        return ApiResponse.success("Data scope updated");
    }

    private static Role role(String s) {
        try {
            String n = s.toUpperCase(Locale.ROOT);
            return Role.valueOf(n.startsWith("ROLE_") ? n : "ROLE_" + n);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown role " + s);
        }
    }
}
