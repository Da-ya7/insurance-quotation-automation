
package com.insurance.quotation.controller;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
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

    // ------------------------------------------------------------
    // USER MANAGEMENT PERMISSIONS
    // MAIN ADMIN: CAN CREATE ADMIN SUBACCOUNTS
    // MAIN VIEWER: CAN CREATE VIEWER SUBACCOUNTS
    // SUBACCOUNTS: CANNOT CREATE USERS
    // ------------------------------------------------------------

    @GetMapping("/permissions")
    public ResponseEntity<?> getUserManagementPermissions(
            Authentication authentication) {

        if (authentication == null
                || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Authentication is required"));
        }

        try {
            User loggedInUser =
                    userManagementService.getUserByEmail(
                            authentication.getName());

            boolean canCreateUsers = false;

            if (loggedInUser.getRole() == UserRole.ADMIN) {

                canCreateUsers =
                        userManagementService.isMainAdmin(
                                loggedInUser.getId());

            } else if (loggedInUser.getRole() == UserRole.VIEWER) {

                canCreateUsers =
                        userManagementService.isMainViewer(
                                loggedInUser.getId());
            }

            return ResponseEntity.ok(
                    Map.of("canCreateUsers", canCreateUsers)
            );

        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // ------------------------------------------------------------
    // GET USERS
    // MAIN ADMIN: ALL USERS
    // ADMIN SUBACCOUNT: NOT ALLOWED
    // VIEWER: ONLY VIEWER ACCOUNTS CREATED BY THEM
    // ------------------------------------------------------------

    @GetMapping
    public ResponseEntity<?> getAllUsers(
            Authentication authentication) {

        if (authentication == null
                || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Authentication is required"));
        }

        try {
            User loggedInUser =
                    userManagementService.getUserByEmail(
                            authentication.getName());

            List<User> users;

            if (loggedInUser.getRole() == UserRole.ADMIN) {

                if (!userManagementService.isMainAdmin(
                        loggedInUser.getId())) {

                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Only the main Admin can manage users"
                            ));
                }

                users = userManagementService.getAllUsers();

            } else if (loggedInUser.getRole() == UserRole.VIEWER) {

                users = userManagementService
                        .getUsersCreatedByViewer(loggedInUser.getId());

            } else {

                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of(
                                "message",
                                "You are not allowed to view users"
                        ));
            }

            return ResponseEntity.ok(
                    users.stream()
                            .map(this::toResponse)
                            .toList()
            );

        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", e.getMessage()));

        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // ------------------------------------------------------------
    // CREATE USER
    // MAIN ADMIN: CAN CREATE ADMIN SUBACCOUNTS
    // MAIN VIEWER: CAN CREATE VIEWER SUBACCOUNTS
    // SUBACCOUNTS: CANNOT CREATE USERS
    // ------------------------------------------------------------

    @PostMapping
    public ResponseEntity<?> createUser(
            @RequestBody(required = false) CreateUserRequest request,
            Authentication authentication) {

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Request body is required"));
        }

        if (authentication == null
                || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Authentication is required"));
        }

        try {
            User loggedInUser =
                    userManagementService.getUserByEmail(
                            authentication.getName());

            if (request.role() == null) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "User role is required"));
            }

            User user;

            if (loggedInUser.getRole() == UserRole.ADMIN) {

                if (!userManagementService.isMainAdmin(
                        loggedInUser.getId())) {

                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Only the main Admin can create users"
                            ));
                }

                if (request.role() == UserRole.ADMIN) {

                    user = userManagementService.createAdminUser(
                            request.name(),
                            request.email(),
                            request.password(),
                            loggedInUser.getId()
                    );

                } else if (request.role() == UserRole.VIEWER) {

                    user = userManagementService.createUser(
                            request.name(),
                            request.email(),
                            request.password(),
                            UserRole.VIEWER
                    );

                } else {

                    return ResponseEntity.badRequest()
                            .body(Map.of(
                                    "message",
                                    "Only ADMIN and VIEWER roles are supported"
                            ));
                }

            } else if (loggedInUser.getRole() == UserRole.VIEWER) {

                if (!userManagementService.isMainViewer(
                        loggedInUser.getId())) {

                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Only the main Viewer can create Viewer accounts"
                            ));
                }

                if (request.role() != UserRole.VIEWER) {
                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Viewer users can create only Viewer accounts"
                            ));
                }

                user = userManagementService.createViewerUser(
                        request.name(),
                        request.email(),
                        request.password(),
                        loggedInUser.getId()
                );

            } else {

                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of(
                                "message",
                                "You are not allowed to create users"
                        ));
            }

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

    // ------------------------------------------------------------
    // UPDATE USER ROLE
    // MAIN ADMIN: CAN UPDATE USERS
    // ADMIN SUBACCOUNT: NOT ALLOWED
    // VIEWER: ONLY THEIR OWN VIEWER SUBACCOUNTS
    // ------------------------------------------------------------

    @PutMapping("/{userId}/role")
    public ResponseEntity<?> updateUserRole(
            @PathVariable Long userId,
            @RequestBody(required = false) UpdateRoleRequest request,
            Authentication authentication) {

        if (request == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Request body is required"));
        }

        if (request.role() == null) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "User role is required"));
        }

        if (authentication == null
                || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Authentication is required"));
        }

        try {
            User loggedInUser =
                    userManagementService.getUserByEmail(
                            authentication.getName());

            User user;

            if (loggedInUser.getRole() == UserRole.ADMIN) {

                if (!userManagementService.isMainAdmin(
                        loggedInUser.getId())) {

                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Only the main Admin can update users"
                            ));
                }

                if (request.role() != UserRole.ADMIN
                        && request.role() != UserRole.VIEWER) {

                    return ResponseEntity.badRequest()
                            .body(Map.of(
                                    "message",
                                    "Only ADMIN and VIEWER roles are supported"
                            ));
                }

                user = userManagementService.updateUserRole(
                        userId,
                        request.role()
                );

            } else if (loggedInUser.getRole() == UserRole.VIEWER) {

                user = userManagementService.updateViewerUserRole(
                        userId,
                        request.role(),
                        loggedInUser.getId()
                );

            } else {

                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of(
                                "message",
                                "You are not allowed to update users"
                        ));
            }

            return ResponseEntity.ok(toResponse(user));

        } catch (IllegalArgumentException e) {

            if ("User not found".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", e.getMessage()));
            }

            return ResponseEntity.badRequest()
                    .body(Map.of("message", e.getMessage()));

        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    // ------------------------------------------------------------
    // DELETE USER
    // MAIN ADMIN: CAN DELETE USERS
    // ADMIN SUBACCOUNT: NOT ALLOWED
    // VIEWER: ONLY THEIR OWN VIEWER SUBACCOUNTS
    // ------------------------------------------------------------

    @DeleteMapping("/{userId}")
    public ResponseEntity<?> deleteUser(
            @PathVariable Long userId,
            Principal principal) {

        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Authentication is required"));
        }

        try {
            String loggedInEmail = principal.getName();

            User loggedInUser =
                    userManagementService.getUserByEmail(loggedInEmail);

            if (loggedInUser.getRole() == UserRole.ADMIN) {

                if (!userManagementService.isMainAdmin(
                        loggedInUser.getId())) {

                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(Map.of(
                                    "message",
                                    "Only the main Admin can delete users"
                            ));
                }

                userManagementService.deleteUser(
                        userId,
                        loggedInEmail
                );

            } else if (loggedInUser.getRole() == UserRole.VIEWER) {

                userManagementService.deleteViewerUser(
                        userId,
                        loggedInEmail,
                        loggedInUser.getId()
                );

            } else {

                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of(
                                "message",
                                "You are not allowed to delete users"
                        ));
            }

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

    // ------------------------------------------------------------
    // SAFE RESPONSE
    // RETURNS PARENT ACCOUNT DETAILS
    // NEVER RETURNS PASSWORD HASH OR CREATED BY ENTITY
    // ------------------------------------------------------------

    private Map<String, Object> toResponse(User user) {

        Map<String, Object> response = new LinkedHashMap<>();

        response.put("id", user.getId());
        response.put("name", user.getName());
        response.put("email", user.getEmail());
        response.put("role", user.getRole().name());

        // Return only scalar parent details.
        // Do not expose the complete User entity.
        if (user.getCreatedBy() != null) {

            response.put(
                    "createdById",
                    user.getCreatedBy().getId()
            );

            response.put(
                    "createdByName",
                    user.getCreatedBy().getName()
            );

        } else {

            response.put("createdById", null);
            response.put("createdByName", null);
        }

        return response;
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
