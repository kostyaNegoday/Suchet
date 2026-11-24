package ru.suchet.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface UserRepository extends JpaRepository<AppUser, String> {
    List<AppUser> findAllByOrderByUsernameAsc();
}
