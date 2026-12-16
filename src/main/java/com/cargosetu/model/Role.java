package com.cargosetu.model;

import com.cargosetu.abstracts.AbstractModel;
import jakarta.persistence.*;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "tblm_roles")
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class Role extends AbstractModel {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "role_id")
    private Long rolesId;
    /** Unique per company (company_id + code); see RoleCodeIndexFix. */
    @Column(name = "code", nullable = false, length = 50)
    private String code;
    @Column(name = "role_name", nullable = false, length = 100)
    private String roleName;
    @Column(name = "description", columnDefinition = "TEXT")
    private String discription;
    @Column(name = "scope", nullable = false, length = 50)
    private String scope;

    @Column(name = "company_id")
    private Integer companyId;

    @Column(name = "is_show",columnDefinition = "BOOLEAN DEFAULT TRUE", nullable = false)
    private boolean isShow = true;

    /** tblm_role_template.code this role was made from, or null. */
    @Column(name = "template_code", length = 50)
    private String templateCode;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "tblm_role_permissions",
            joinColumns = @JoinColumn(name = "role_id"),
            inverseJoinColumns = @JoinColumn(name = "permission_id")
    )
    private Set<Permission> permissions = new HashSet<>();

    public Role(){}

    public Role(String code, String roleName, String discription, String scope,boolean isShow) {
        this.code = code;
        this.roleName = roleName;
        this.discription = discription;
        this.scope = scope;
        this.isShow = isShow;
    }

}
