package com.cargosetu.repo;

import com.cargosetu.model.OptionItemI18n;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OptionItemI18nRepository extends JpaRepository<OptionItemI18n, Long> {

    List<OptionItemI18n> findByLang(String lang);

    List<OptionItemI18n> findByListCodeAndLang(String listCode, String lang);

    Optional<OptionItemI18n> findByListCodeAndCodeAndLang(String listCode, String code, String lang);
}
