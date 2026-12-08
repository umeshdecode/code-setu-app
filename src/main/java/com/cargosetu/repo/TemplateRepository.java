package com.cargosetu.repo;

import com.cargosetu.model.Template;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TemplateRepository extends JpaRepository<Template, Long> {
    Optional<Template> findByType(String type);

    Page<Template> findByTypeOrderByIsFavoriteTemplateDesc(String type, Pageable pageable);

    Optional<Template> findByTypeAndIsFavoriteTemplateTrue(String type);

    /** First template of a type; safe when several exist (findByType fails then). */
    Optional<Template> findFirstByTypeOrderByIdAsc(String type);

    Optional<Template> findFirstByTypeAndNameAndCompanyIdIsNull(String type, String name);

    /** Built-in template of a type in one style. */
    Optional<Template> findFirstByTypeAndStyleCodeAndCompanyIdIsNull(String type, String styleCode);

    /** Templates a company may use: built-in ones and its own uploads. */
    @org.springframework.data.jpa.repository.Query("select t from Template t where t.type = :type and (t.companyId is null or t.companyId = :companyId) and (t.isActive is null or t.isActive = true) order by t.id")
    java.util.List<Template> findUsable(@org.springframework.data.repository.query.Param("type") String type,
                                        @org.springframework.data.repository.query.Param("companyId") Long companyId);
}
