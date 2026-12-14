package com.cargosetu.links;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DocumentLinkRepository extends JpaRepository<DocumentLink, Long> {
    List<DocumentLink> findByCompanyIdAndParentTypeAndParentId(Integer companyId, String parentType, Long parentId);

    List<DocumentLink> findByCompanyIdAndChildTypeAndChildId(Integer companyId, String childType, Long childId);

    boolean existsByCompanyIdAndParentTypeAndParentIdAndChildTypeAndChildId(Integer companyId, String parentType, Long parentId,
                                                                            String childType, Long childId);
}
