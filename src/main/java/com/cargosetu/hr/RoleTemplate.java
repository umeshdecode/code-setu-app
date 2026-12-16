package com.cargosetu.hr;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A ready-made role (HR Manager, Accountant, Supervisor ...) that companies copy and then edit. */
@Entity
@Table(name = "tblm_role_template")
@Getter
@Setter
@NoArgsConstructor
public class RoleTemplate {
    @Id
    @Column(name = "code", length = 50)
    private String code;
    @Column(name = "name", nullable = false, length = 100)
    private String name;
    @Column(name = "name_hi", length = 150)
    private String nameHi;
    @Column(name = "description", length = 500)
    private String description;
    @Column(name = "description_hi", length = 700)
    private String descriptionHi;
    /** ALL, or a comma list of BUSINESS_TYPE codes. */
    @Column(name = "business_types", length = 100)
    private String businessTypes;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "is_active")
    private Boolean isActive = true;

    /** True when a company of this business type should get the template. */
    public boolean appliesTo(String businessType) {
        if (businessTypes == null || businessTypes.isBlank() || "ALL".equalsIgnoreCase(businessTypes.trim())) {
            return true;
        }
        if (businessType == null) {
            return true;
        }
        for (String t : businessTypes.split(",")) {
            if (t.trim().equalsIgnoreCase(businessType)) return true;
        }
        return false;
    }
}
