package com.cargosetu.model;

import jakarta.persistence.*;
import lombok.Data;

/**
 * One entry of a configurable dropdown/option list (business types, GST
 * registration types, brand colours, document types, states ...). Lists are
 * seeded by Liquibase and can be extended through the admin API without a
 * code change. {@code metaJson} holds small list-specific attributes, e.g.
 * {"modules":[...]} for a business type or {"prefix":"INV"} for a document type.
 */
@Entity
@Table(name = "tblm_option_list",
        uniqueConstraints = @UniqueConstraint(name = "uk_option_list_code", columnNames = {"list_code", "code"}))
@Data
public class OptionItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "list_code", nullable = false, length = 50)
    private String listCode;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "label", nullable = false, length = 150)
    private String label;

    @Column(name = "description", length = 500)
    private String description;

    /** Material icon name for the apps, e.g. "local_shipping". */
    @Column(name = "icon", length = 50)
    private String icon;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @Column(name = "meta_json", length = 2000)
    private String metaJson;
}
