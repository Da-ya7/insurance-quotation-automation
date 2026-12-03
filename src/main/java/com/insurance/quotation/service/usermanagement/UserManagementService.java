
package com.insurance.quotation.service.usermanagement;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;
import com.insurance.quotation.repository.AuditLogRepository;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.RequestApprovalRepository;
import com.insurance.quotation.repository.UserRepository;

@Service
public class UserManagementService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogRepository auditLogRepository;
    private final QuotationRequestRepository quotationRequestRepository;
    private final RequestApprovalRepository requestApprovalRepository;

    public UserManagementService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuditLogRepository auditLogRepository,
            QuotationRequestRepository quotationRequestRepository,
            RequestApprovalRepository requestApprovalRepository) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogRepository = auditLogRepository;
        this.quotationRequestRepository = quotationRequestRepository;
        this.requestApprovalRepository = requestApprovalRepository;
    }

    @Transactional(readOnly = true)
    public List<User> getAllUsers() {
        return userRepository.findAll()
                .stream()
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    @Transactional
    public User createUser(
            String name,
            String email,
            String password,
            UserRole role) {

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }

        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException(
                    "Password must contain at least 8 characters");
        }

        if (role == null) {
            throw new IllegalArgumentException("User role is required");
        }

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException(
                    "A user with this email already exists");
        }

        User user = new User();
        user.setName(name.trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role);

        return userRepository.save(user);
    }

    @Transactional
    public User updateUserRole(Long userId, UserRole role) {

        if (userId == null) {
            throw new IllegalArgumentException("User ID is required");
        }

        if (role == null) {
            throw new IllegalArgumentException("User role is required");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        user.setRole(role);
        user.setUpdatedAt(LocalDateTime.now());

        return userRepository.saveAndFlush(user);
    }

    @Transactional
    public void deleteUser(Long userId, String loggedInEmail) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (loggedInEmail != null
                && user.getEmail().equalsIgnoreCase(loggedInEmail)) {
            throw new IllegalStateException(
                    "You cannot delete your own account");
        }

        if (user.getRole() == UserRole.ADMIN
                && userRepository.countByRole(UserRole.ADMIN) <= 1) {
            throw new IllegalStateException(
                    "The last ADMIN account cannot be deleted");
        }

        long auditCount =
                auditLogRepository.countByUserId(userId);

        long assignedRequestCount =
                quotationRequestRepository.countByAssignedTo_Id(userId);

        long approvalRequestedCount =
                requestApprovalRepository.countByRequestedBy_Id(userId);

        long approvalDecisionCount =
                requestApprovalRepository.countByDecidedBy_Id(userId);

        if (auditCount > 0
                || assignedRequestCount > 0
                || approvalRequestedCount > 0
                || approvalDecisionCount > 0) {

            throw new IllegalStateException(
                    "This user has linked records and cannot be deleted");
        }

        userRepository.delete(user);
    }
}
