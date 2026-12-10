
package com.insurance.quotation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;

public interface UserRepository extends JpaRepository<User, Long> {

    // FIND USER BY EMAIL
    Optional<User> findByEmail(String email);

    // CHECK WHETHER EMAIL ALREADY EXISTS
    boolean existsByEmail(String email);

    // FIND USERS BY ROLE
    List<User> findByRole(UserRole role);

    // FIND ACTIVE USERS BY ROLE
    List<User> findByRoleAndIsActiveTrue(UserRole role);

    // FIND USERS CREATED BY A PARTICULAR USER WITH A ROLE
    List<User> findByCreatedBy_IdAndRole(
            Long createdById,
            UserRole role
    );

    // FIND ACTIVE USERS CREATED BY A PARTICULAR USER WITH A ROLE
    List<User> findByCreatedBy_IdAndRoleAndIsActiveTrue(
            Long createdById,
            UserRole role
    );

    // COUNT USERS WITH A PARTICULAR ROLE
    long countByRole(UserRole role);

    // COUNT ACTIVE USERS WITH A PARTICULAR ROLE
    long countByRoleAndIsActiveTrue(UserRole role);

    // COUNT ALL USERS CREATED BY A PARTICULAR USER
    long countByCreatedBy_Id(Long createdById);

    // COUNT ACTIVE USERS CREATED BY A PARTICULAR USER
    long countByCreatedBy_IdAndIsActiveTrue(Long createdById);

    // COUNT USERS CREATED BY A PARTICULAR USER WITH A ROLE
    long countByCreatedBy_IdAndRole(
            Long createdById,
            UserRole role
    );

    // COUNT ACTIVE USERS CREATED BY A PARTICULAR USER WITH A ROLE
    long countByCreatedBy_IdAndRoleAndIsActiveTrue(
            Long createdById,
            UserRole role
    );
}
