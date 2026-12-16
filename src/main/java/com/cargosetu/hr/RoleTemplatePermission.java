package com.cargosetu.hr;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.Objects;

/** One permission (or prefix pattern ending in *) of a role template, with its scope. */
@Entity
@Table(name = "tblm_role_template_permission")
@IdClass(RoleTemplatePermission.Key.class)
@Getter
@Setter
@NoArgsConstructor
public class RoleTemplatePermission {
    @Id
    @Column(name = "template_code", length = 50)
    private String templateCode;
    @Id
    @Column(name = "permission_pattern", length = 100)
    private String permissionPattern;
    @Column(name = "scope", nullable = false, length = 20)
    private String scope;

    @Getter
    @Setter
    @NoArgsConstructor
    public static class Key implements Serializable {
        private String templateCode;
        private String permissionPattern;

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key k)) return false;
            return Objects.equals(templateCode, k.templateCode) && Objects.equals(permissionPattern, k.permissionPattern);
        }

        @Override
        public int hashCode() {
            return Objects.hash(templateCode, permissionPattern);
        }
    }
}
