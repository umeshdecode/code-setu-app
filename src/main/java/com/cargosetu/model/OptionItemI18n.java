package com.cargosetu.model;

import jakarta.persistence.*;
import lombok.Data;

/**
 * A translated label (and optional description) of one option list entry, for one
 * language. A missing row falls back to the English label in {@code tblm_option_list}.
 */
@Entity
@Table(name = "tblm_option_list_i18n",
        uniqueConstraints = @UniqueConstraint(name = "uk_option_list_i18n", columnNames = {"list_code", "code", "lang"}))
@Data
public class OptionItemI18n {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "list_code", nullable = false, length = 50)
    private String listCode;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    /** APP_LANGUAGE code, e.g. HI. */
    @Column(name = "lang", nullable = false, length = 10)
    private String lang;

    @Column(name = "label", length = 150)
    private String label;

    @Column(name = "description", length = 500)
    private String description;
}
