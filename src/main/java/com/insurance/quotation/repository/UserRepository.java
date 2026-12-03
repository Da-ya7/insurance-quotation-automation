
package com.insurance.quotation.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.insurance.quotation.entity.User;
import com.insurance.quotation.entity.enums.UserRole;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    List<User> findByRole(UserRole role);

    // Count users with a particular role (used to protect the last ADMIN)
    long countByRole(UserRole role);
}
