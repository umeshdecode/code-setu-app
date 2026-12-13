package com.cargosetu.service;

import com.cargosetu.config.CacheConfig;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.OptionItemI18n;
import com.cargosetu.repo.OptionItemI18nRepository;
import com.cargosetu.repo.OptionItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Cached reads of option lists. Writes go through {@link #save} / {@link #evictAll} so the cache stays fresh. */
@Service
@RequiredArgsConstructor
public class OptionCatalog {

    private final OptionItemRepository repository;
    private final OptionItemI18nRepository i18nRepository;

    @Cacheable(value = CacheConfig.CACHE_OPTION_LISTS, key = "#listCode")
    public List<OptionItem> activeList(String listCode) {
        return List.copyOf(repository.findByListCodeAndIsActiveTrueOrderBySortOrderAscLabelAsc(listCode));
    }

    /** Translations for one language, keyed "LIST_CODE|CODE". Empty for English. */
    @Cacheable(value = CacheConfig.CACHE_OPTION_LISTS, key = "'i18n:' + #lang")
    public Map<String, OptionItemI18n> translations(String lang) {
        Map<String, OptionItemI18n> map = new HashMap<>();
        if (lang == null || "EN".equals(lang)) return Map.of();
        for (OptionItemI18n t : i18nRepository.findByLang(lang)) {
            map.put(t.getListCode() + "|" + t.getCode(), t);
        }
        return Map.copyOf(map);
    }

    @CacheEvict(value = CacheConfig.CACHE_OPTION_LISTS, allEntries = true)
    public OptionItemI18n saveTranslation(OptionItemI18n item) {
        return i18nRepository.save(item);
    }

    @CacheEvict(value = CacheConfig.CACHE_OPTION_LISTS, allEntries = true)
    public OptionItem save(OptionItem item) {
        return repository.save(item);
    }

    @CacheEvict(value = CacheConfig.CACHE_OPTION_LISTS, allEntries = true)
    public void evictAll() {
        // cache cleared by annotation
    }
}
