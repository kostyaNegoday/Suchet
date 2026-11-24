package ru.suchet.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "region")
class Region {
    @Id
    @Column(length = 30)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    protected Region() {}

    String code() { return code; }
    String name() { return name; }
}
