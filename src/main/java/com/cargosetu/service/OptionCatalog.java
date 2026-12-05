package com.cargosetu.service;

import com.cargosetu.config.CacheConfig;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.OptionItemRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.List;

/** Cached reads of option lists. Writes go through {@link #save} / {@link #evictAll} so the cache stays fresh. */
@Service
@RequiredArgsConstructor
public class OptionCatalog {

    private final OptionItemRepository repository;

    @Cacheable(value = CacheConfig.CACHE_OPTION_LISTS, key = "#listCode")
    public List<OptionItem> activeList(String listCode) {
        return List.copyOf(repository.findByListCodeAndIsActiveTrueOrderBySortOrderAscLabelAsc(listCode));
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
