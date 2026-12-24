package com.optiroute.backend.repository;

import com.optiroute.backend.entity.User;
import com.optiroute.backend.type.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.List;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByLogin(String login);

    boolean existsByLogin(String login);

    boolean existsByLoginAndIdNot(String login, Long id);

    List<User> findAllByRole(UserRole role);
}