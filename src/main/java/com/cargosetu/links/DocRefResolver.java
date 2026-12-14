package com.cargosetu.links;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Looks up documents of some types for the link views. One bean per module. */
public interface DocRefResolver {
    /** DocType codes this resolver knows. */
    Set<String> types();

    /** Short views of these documents of one company, by id. Missing or deleted ones are left out. */
    Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids);

    /** The id of a document of this company by its uuid. */
    Optional<Long> idOf(String type, Integer companyId, String uuid);
}
