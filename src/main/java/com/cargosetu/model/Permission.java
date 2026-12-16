package com.cargosetu.model;

import com.cargosetu.abstracts.AbstractModel;
import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(name = "tblm_permissions")
@Data
public class Permission extends AbstractModel {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "permission_id")
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false, length = 50)
    private String module;

    /** Hindi name for the role editor. */
    @Column(name = "label_hi", length = 200)
    private String labelHi;

    /** Only the platform super admin may hold this permission (e.g. system configuration). */
    @Column(name = "superadmin_only", nullable = false)
    private Boolean superadminOnly = false;

    public boolean isSuperadminOnlyPermission() {
        return Boolean.TRUE.equals(superadminOnly);
    }

}
