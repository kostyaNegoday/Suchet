package ru.suchet.access;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

interface BranchRepository extends JpaRepository<Branch, String> {
    @EntityGraph(attributePaths = "region")
    List<Branch> findAllByOrderByCodeAsc();

    @EntityGraph(attributePaths = "region")
    List<Branch> findAllByRegion_CodeOrderByCodeAsc(String regionCode);

    @EntityGraph(attributePaths = "region")
    List<Branch> findAllByCodeInOrderByCodeAsc(Collection<String> codes);
}
