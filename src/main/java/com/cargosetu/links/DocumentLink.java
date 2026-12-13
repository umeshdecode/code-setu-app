package com.cargosetu.links;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** One document made from another: a proforma from a quotation, an invoice from a proforma, a delivery receipt from an LR. */
@Entity
@Table(name = "tbl_document_link")
@Getter
@Setter
@NoArgsConstructor
public class DocumentLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "parent_type", nullable = false, length = 30)
    private String parentType;
    @Column(name = "parent_id", nullable = false)
    private Long parentId;
    @Column(name = "child_type", nullable = false, length = 30)
    private String childType;
    @Column(name = "child_id", nullable = false)
    private Long childId;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
}
