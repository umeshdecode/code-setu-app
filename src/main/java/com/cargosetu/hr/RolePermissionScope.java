package com.cargosetu.hr;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.Objects;

/**
 * Data scope of one permission inside one role (OWN, TEAM, BRANCH, COMPANY).
 * No row means COMPANY, which is what every role had before scopes existed.
 */
@Entity
@Table(name = "tblm_role_permission_scope")
@IdClass(RolePermissionScope.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class RolePermissionScope {

    @Id
    @Column(name = "role_id")
    private Long roleId;

    @Id
    @Column(name = "permission_id")
    private Long permissionId;

    @Column(name = "scope", nullable = false, length = 20)
    private String scope;

    public RolePermissionScope(Long roleId, Long permissionId, String scope) {
        this.roleId = roleId;
        this.permissionId = permissionId;
        this.scope = scope;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Key implements Serializable {
        private Long roleId;
        private Long permissionId;

        public Key(Long roleId, Long permissionId) {
            this.roleId = roleId;
            this.permissionId = permissionId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key k)) return false;
            return Objects.equals(roleId, k.roleId) && Objects.equals(permissionId, k.permissionId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(roleId, permissionId);
        }
    }
}
