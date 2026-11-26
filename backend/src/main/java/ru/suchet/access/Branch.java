package ru.suchet.access;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "branch")
class Branch {
    @Id
    @Column(length = 30)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(nullable = false, length = 240)
    private String address;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "region_code", nullable = false)
    private Region region;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "type_code", nullable = false)
    private BranchType type;

    @Column(precision = 12, scale = 2)
    private BigDecimal area;

    private Integer floors;

    @Column(name = "opening_hours", length = 300)
    private String openingHours;

    @Column(name = "responsible_people", length = 500)
    private String responsiblePeople;

    @Column(name = "photo_id")
    private UUID photoId;

    @Column(name = "directory_source", length = 250)
    private String directorySource;

    @Column(name = "directory_as_of")
    private LocalDate directoryAsOf;

    protected Branch() {}

    String code() { return code; }
    String name() { return name; }
    String address() { return address; }
    Region region() { return region; }
    BranchType type() { return type; }
    BigDecimal area() { return area; }
    Integer floors() { return floors; }
    String openingHours() { return openingHours; }
    String responsiblePeople() { return responsiblePeople; }
    UUID photoId() { return photoId; }
    String directorySource() { return directorySource; }
    LocalDate directoryAsOf() { return directoryAsOf; }
}
