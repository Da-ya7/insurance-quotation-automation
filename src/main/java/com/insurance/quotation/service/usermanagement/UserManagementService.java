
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

    private static final int MAX_ADMIN_SUBACCOUNTS = 2;
    private static final int MAX_VIEWER_SUBACCOUNTS = 2;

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

    // ------------------------------------------------------------
    // GET USER BY EMAIL
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public User getUserByEmail(String email) {

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }

        return userRepository.findByEmail(
                email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));
    }

    // ------------------------------------------------------------
    // CHECK MAIN ADMIN
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public boolean isMainAdmin(Long adminId) {

        User admin = userRepository.findById(adminId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Admin not found"));

        return admin.isActive()
                && admin.getRole() == UserRole.ADMIN
                && admin.getCreatedBy() == null;
    }

    // ------------------------------------------------------------
    // CHECK MAIN VIEWER
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public boolean isMainViewer(Long viewerId) {

        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Viewer not found"));

        return viewer.isActive()
                && viewer.getRole() == UserRole.VIEWER
                && viewer.getCreatedBy() == null;
    }

    // ------------------------------------------------------------
    // ADMIN: GET ALL ACTIVE USERS
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<User> getAllUsers() {

        return userRepository.findAll()
                .stream()
                .filter(User::isActive)
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    // ------------------------------------------------------------
    // MAIN ADMIN: GET ACTIVE ADMIN SUBACCOUNTS
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<User> getUsersCreatedByAdmin(Long adminId) {

        User admin = userRepository.findById(adminId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Admin not found"));

        if (!admin.isActive()
                || admin.getRole() != UserRole.ADMIN
                || admin.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the main Admin can manage Admin subaccounts");
        }

        return userRepository
                .findByCreatedBy_IdAndRoleAndIsActiveTrue(
                        adminId, UserRole.ADMIN)
                .stream()
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    // ------------------------------------------------------------
    // VIEWER: GET ACTIVE VIEWER SUBACCOUNTS
    // ------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<User> getUsersCreatedByViewer(Long viewerId) {

        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Viewer not found"));

        if (!viewer.isActive()
                || viewer.getRole() != UserRole.VIEWER) {

            throw new IllegalStateException(
                    "Only active Viewer accounts can access this feature");
        }

        return userRepository
                .findByCreatedBy_IdAndRoleAndIsActiveTrue(
                        viewerId, UserRole.VIEWER)
                .stream()
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    // ------------------------------------------------------------
    // ADMIN: CREATE TOP-LEVEL USER
    // ------------------------------------------------------------

    @Transactional
    public User createUser(
            String name,
            String email,
            String password,
            UserRole role) {

        return saveUser(name, email, password, role, null);
    }

    // ------------------------------------------------------------
    // MAIN ADMIN: CREATE ADMIN SUBACCOUNT
    // MAXIMUM TWO ACTIVE ADMIN SUBACCOUNTS
    // ------------------------------------------------------------

    @Transactional
    public User createAdminUser(
            String name,
            String email,
            String password,
            Long creatorId) {

        User creator = userRepository.findById(creatorId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Admin not found"));

        if (!creator.isActive()
                || creator.getRole() != UserRole.ADMIN
                || creator.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Admin can create Admin accounts");
        }

        long existingAdminUsers =
                userRepository.countByCreatedBy_IdAndRoleAndIsActiveTrue(
                        creatorId, UserRole.ADMIN);

        if (existingAdminUsers >= MAX_ADMIN_SUBACCOUNTS) {

            throw new IllegalStateException(
                    "The main Admin can create a maximum of two active Admin subaccounts");
        }

        return saveUser(
                name,
                email,
                password,
                UserRole.ADMIN,
                creator
        );
    }

    // ------------------------------------------------------------
    // MAIN VIEWER: CREATE VIEWER SUBACCOUNT
    // MAXIMUM TWO ACTIVE VIEWER SUBACCOUNTS
    // ------------------------------------------------------------

    @Transactional
    public User createViewerUser(
            String name,
            String email,
            String password,
            Long creatorId) {

        User creator = userRepository.findById(creatorId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Viewer not found"));

        if (!creator.isActive()
                || creator.getRole() != UserRole.VIEWER
                || creator.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Viewer can create Viewer accounts");
        }

        long existingViewerUsers =
                userRepository.countByCreatedBy_IdAndRoleAndIsActiveTrue(
                        creatorId, UserRole.VIEWER);

        if (existingViewerUsers >= MAX_VIEWER_SUBACCOUNTS) {

            throw new IllegalStateException(
                    "The main Viewer can create a maximum of two active Viewer subaccounts");
        }

        return saveUser(
                name,
                email,
                password,
                UserRole.VIEWER,
                creator
        );
    }

    // ------------------------------------------------------------
    // SHARED USER CREATION AND VALIDATION
    // ------------------------------------------------------------

    private User saveUser(
            String name,
            String email,
            String password,
            UserRole role,
            User createdBy) {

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

        String normalizedEmail =
                email.trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException(
                    "A user with this email already exists");
        }

        User user = new User();
        user.setName(name.trim());
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role);
        user.setActive(true);
        user.setCreatedBy(createdBy);

        return userRepository.save(user);
    }

    // ------------------------------------------------------------
    // ADMIN: UPDATE USER ROLE
    // ------------------------------------------------------------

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

        if (!user.isActive()) {
            throw new IllegalStateException(
                    "Inactive users cannot be updated");
        }

        user.setRole(role);
        user.setUpdatedAt(LocalDateTime.now());

        return userRepository.saveAndFlush(user);
    }

    // ------------------------------------------------------------
    // MAIN ADMIN: UPDATE THEIR OWN ADMIN SUBACCOUNT
    // ------------------------------------------------------------

    @Transactional
    public User updateAdminUserRole(
            Long userId,
            UserRole role,
            Long adminId) {

        if (role != UserRole.ADMIN) {
            throw new IllegalArgumentException(
                    "Admin subaccounts must have the ADMIN role");
        }

        User admin = userRepository.findById(adminId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Admin not found"));

        if (!admin.isActive()
                || admin.getRole() != UserRole.ADMIN
                || admin.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Admin can manage Admin subaccounts");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (!user.isActive()
                || user.getCreatedBy() == null
                || !user.getCreatedBy().getId().equals(adminId)
                || user.getRole() != UserRole.ADMIN) {

            throw new IllegalStateException(
                    "You can manage only active Admin accounts created by you");
        }

        user.setUpdatedAt(LocalDateTime.now());

        return userRepository.saveAndFlush(user);
    }

    // ------------------------------------------------------------
    // MAIN VIEWER: UPDATE THEIR OWN VIEWER SUBACCOUNT
    // ------------------------------------------------------------

    @Transactional
    public User updateViewerUserRole(
            Long userId,
            UserRole role,
            Long viewerId) {

        if (role != UserRole.VIEWER) {
            throw new IllegalArgumentException(
                    "Viewer accounts cannot be assigned another role");
        }

        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Viewer not found"));

        if (!viewer.isActive()
                || viewer.getRole() != UserRole.VIEWER
                || viewer.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Viewer can manage Viewer subaccounts");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (!user.isActive()
                || user.getCreatedBy() == null
                || !user.getCreatedBy().getId().equals(viewerId)
                || user.getRole() != UserRole.VIEWER) {

            throw new IllegalStateException(
                    "You can manage only active Viewer accounts created by you");
        }

        user.setUpdatedAt(LocalDateTime.now());

        return userRepository.saveAndFlush(user);
    }

    // ------------------------------------------------------------
    // ADMIN: DELETE USER
    // ------------------------------------------------------------

    @Transactional
    public void deleteUser(Long userId, String loggedInEmail) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        validateDeletion(user, loggedInEmail);

        userRepository.delete(user);
    }

    // ------------------------------------------------------------
    // MAIN ADMIN: DELETE THEIR OWN ADMIN SUBACCOUNT
    // ------------------------------------------------------------

    @Transactional
    public void deleteAdminUser(
            Long userId,
            String loggedInEmail,
            Long adminId) {

        User admin = userRepository.findById(adminId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Admin not found"));

        if (!admin.isActive()
                || admin.getRole() != UserRole.ADMIN
                || admin.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Admin can manage Admin subaccounts");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (!user.isActive()
                || user.getCreatedBy() == null
                || !user.getCreatedBy().getId().equals(adminId)
                || user.getRole() != UserRole.ADMIN) {

            throw new IllegalStateException(
                    "You can delete only active Admin accounts created by you");
        }

        validateDeletion(user, loggedInEmail);

        userRepository.delete(user);
    }

    // ------------------------------------------------------------
    // MAIN VIEWER: DELETE THEIR OWN VIEWER SUBACCOUNT
    // ------------------------------------------------------------

    @Transactional
    public void deleteViewerUser(
            Long userId,
            String loggedInEmail,
            Long viewerId) {

        User viewer = userRepository.findById(viewerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Viewer not found"));

        if (!viewer.isActive()
                || viewer.getRole() != UserRole.VIEWER
                || viewer.getCreatedBy() != null) {

            throw new IllegalStateException(
                    "Only the active main Viewer can manage Viewer subaccounts");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalArgumentException("User not found"));

        if (!user.isActive()
                || user.getCreatedBy() == null
                || !user.getCreatedBy().getId().equals(viewerId)
                || user.getRole() != UserRole.VIEWER) {

            throw new IllegalStateException(
                    "You can delete only active Viewer accounts created by you");
        }

        validateDeletion(user, loggedInEmail);

        userRepository.delete(user);
    }

    // ------------------------------------------------------------
    // SHARED DELETION VALIDATION
    // ------------------------------------------------------------

    private void validateDeletion(
            User user,
            String loggedInEmail) {

        Long userId = user.getId();

        if (loggedInEmail != null
                && user.getEmail().equalsIgnoreCase(loggedInEmail)) {

            throw new IllegalStateException(
                    "You cannot delete your own account");
        }

        if (user.getRole() == UserRole.ADMIN
                && user.isActive()
                && userRepository.countByRoleAndIsActiveTrue(
                        UserRole.ADMIN) <= 1) {

            throw new IllegalStateException(
                    "The last active ADMIN account cannot be deleted");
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

        if (userRepository.countByCreatedBy_Id(userId) > 0) {

            throw new IllegalStateException(
                    "This user has created other accounts. "
                    + "Those accounts must be handled first.");
        }
    }
}
