package com.cargosetu.links;

import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Records which document was made from which (tbl_document_link) and shows a document's parents
 * and children. Writes happen only when a document is created or converted, never on reads.
 */
@Service
public class DocumentLinkService {

    public record Related(List<DocRef> parents, List<DocRef> children) {
    }

    private final DocumentLinkRepository repository;
    /** Lazy: resolvers (e.g. the voucher service) themselves use this service. */
    private final org.springframework.beans.factory.ObjectProvider<DocRefResolver> resolvers;
    private final OptionListService options;

    public DocumentLinkService(DocumentLinkRepository repository,
                               org.springframework.beans.factory.ObjectProvider<DocRefResolver> resolvers, OptionListService options) {
        this.repository = repository;
        this.resolvers = resolvers;
        this.options = options;
    }

    /** Records that {@code child} was made from {@code parent}. Does nothing if the link is there already. */
    @Transactional
    public void link(Integer companyId, String parentType, Long parentId, String childType, Long childId) {
        if (companyId == null || parentId == null || childId == null) return;
        if (repository.existsByCompanyIdAndParentTypeAndParentIdAndChildTypeAndChildId(companyId, parentType, parentId, childType, childId)) {
            return;
        }
        DocumentLink l = new DocumentLink();
        l.setCompanyId(companyId);
        l.setParentType(parentType);
        l.setParentId(parentId);
        l.setChildType(childType);
        l.setChildId(childId);
        l.setCreatedAt(LocalDateTime.now());
        repository.save(l);
    }

    /** Parents and children of a document, by its type and uuid. */
    @Transactional(readOnly = true)
    public Related related(Integer companyId, String type, String uuid) {
        DocRefResolver r = resolver(type);
        Long id = r.idOf(type, companyId, uuid).orElseThrow(() -> new NoSuchElementException("Document not found"));
        return related(companyId, type, id);
    }

    @Transactional(readOnly = true)
    public Related related(Integer companyId, String type, Long id) {
        List<DocRef> parents = refs(companyId, repository.findByCompanyIdAndChildTypeAndChildId(companyId, type, id).stream()
                .map(l -> Map.entry(l.getParentType(), l.getParentId())).toList());
        List<DocRef> children = refs(companyId, repository.findByCompanyIdAndParentTypeAndParentId(companyId, type, id).stream()
                .map(l -> Map.entry(l.getChildType(), l.getChildId())).toList());
        return new Related(parents, children);
    }

    private List<DocRef> refs(Integer companyId, List<Map.Entry<String, Long>> keys) {
        Map<String, List<Long>> byType = keys.stream().collect(Collectors.groupingBy(Map.Entry::getKey, LinkedHashMap::new,
                Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
        List<DocRef> out = new ArrayList<>();
        byType.forEach((type, ids) -> {
            DocRefResolver r = resolverOrNull(type);
            if (r == null) return;
            Map<Long, DocRef> found = r.find(type, companyId, ids);
            String label = options.find(OptionLists.DOCUMENT_TYPE, type).map(o -> o.getLabel()).orElse(type);
            for (Long id : ids) {
                DocRef ref = found.get(id);
                if (ref != null) out.add(ref.typeLabel() == null ? ref.withTypeLabel(label) : ref);
            }
        });
        return out;
    }

    private DocRefResolver resolver(String type) {
        DocRefResolver r = resolverOrNull(type);
        if (r == null) throw new IllegalArgumentException("Unknown document type " + type);
        return r;
    }

    private DocRefResolver resolverOrNull(String type) {
        if (type == null) return null;
        String t = type.toUpperCase(Locale.ROOT);
        for (DocRefResolver r : resolvers.orderedStream().toList()) if (r.types().contains(t)) return r;
        return null;
    }
}
