package ru.suchet.access;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "branch_type")
class BranchType {
    @Id
    private String code;

    private String name;

    protected BranchType() {}

    String code() { return code; }
    String name() { return name; }
}
