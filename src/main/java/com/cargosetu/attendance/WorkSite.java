package com.cargosetu.attendance;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A place where staff punch (office, godown, yard). Punches farther than the radius are flagged. */
@Entity
@Table(name = "tblm_work_site")
@Getter
@Setter
@NoArgsConstructor
public class WorkSite {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "site_id")
    private Long siteId;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "branch_id")
    private Long branchId;
    @Column(name = "name", nullable = false, length = 120)
    private String name;
    @Column(name = "address", length = 500)
    private String address;
    @Column(name = "latitude", nullable = false)
    private Double latitude;
    @Column(name = "longitude", nullable = false)
    private Double longitude;
    @Column(name = "radius_m")
    private Integer radiusM = 200;
    @Column(name = "is_active")
    private Boolean isActive = true;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
