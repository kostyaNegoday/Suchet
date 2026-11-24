package ru.suchet.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface RegionRepository extends JpaRepository<Region, String> {
    List<Region> findAllByOrderByNameAsc();
}
