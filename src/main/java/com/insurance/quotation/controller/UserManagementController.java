
package com.insurance.quotation.controller;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;
import com.insurance.quotation.service.usermanagement.UserManagementService;

@RestController
@RequestMapping("/api/admin/users")
public class UserManagementController {

    private final UserManagementService userManagementService;

    public UserManagementController(
            UserManagementService userManagementService) {
        this.userManagementService = userManagementService;
    }

    // Get all users
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getAllUsers() {

        List<Map<String, Object>> users =
                userManagementService.getAllUsers()
                        .stream()
                        .map(this::toResponse)
                        .toList();

        return ResponseEntity.ok(users);
    }

    // Create a new user
    @PostMapping
    public ResponseEntity<?> createUser(
            @RequestBody(required = false) CreateUserRequest request) {

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Request body is required"));
        }

        try {
            User user = userManagementService.createUser(
                    request.name(),
                    request.email(),
                    request.password(),
                    request.role()
            );

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(toResponse(user));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", e.getMessage()));

        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // Update an existing user's role
    @PutMapping("/{userId}/role")
    public ResponseEntity<?> updateUserRole(
            @PathVariable Long userId,
            @RequestBody(required = false) UpdateRoleRequest request) {

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Request body is required"));
        }

        if (request.role() == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "User role is required"));
        }

        try {
            User user = userManagementService.updateUserRole(
                    userId,
                    request.role()
            );

            return ResponseEntity.ok(toResponse(user));

        } catch (IllegalArgumentException e) {
            if ("User not found".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", e.getMessage()));
            }

            return ResponseEntity.badRequest()
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // Delete a user safely
    @DeleteMapping("/{userId}")
    public ResponseEntity<?> deleteUser(
            @PathVariable Long userId,
            Principal principal) {

        try {
            String loggedInEmail =
                    principal != null ? principal.getName() : null;

            userManagementService.deleteUser(
                    userId,
                    loggedInEmail
            );

            return ResponseEntity.ok(
                    Map.of("message", "User deleted successfully")
            );

        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", e.getMessage()));

        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // Return safe user details (never return password hash)
    private Map<String, Object> toResponse(User user) {
        return Map.of(
                "id", user.getId(),
                "name", user.getName(),
                "email", user.getEmail(),
                "role", user.getRole().name()
        );
    }

    public record CreateUserRequest(
            String name,
            String email,
            String password,
            UserRole role) {
    }

    public record UpdateRoleRequest(UserRole role) {
    }
}
