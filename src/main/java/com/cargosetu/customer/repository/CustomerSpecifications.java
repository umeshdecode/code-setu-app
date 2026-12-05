package com.cargosetu.customer.repository;

import com.cargosetu.customer.entity.Customer;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Filters for the customer list: company, type, tag, role and a free-text search. */
public final class CustomerSpecifications {

    private CustomerSpecifications() {
    }

    /**
     * @param companyId null for super admin (all companies)
     * @param q         matches name, code, mobile, GSTIN or email
     */
    public static Specification<Customer> filter(Integer companyId, String type, String tag, String role, String q) {
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isFalse(root.get("isDelete")));
            if (companyId != null) p.add(cb.equal(root.get("companyId"), companyId));
            if (hasText(type)) p.add(cb.equal(root.get("customerType"), type.trim().toUpperCase(Locale.ROOT)));
            if (hasText(tag)) {
                Join<Customer, String> tags = root.join("tags");
                p.add(cb.equal(tags, tag.trim().toUpperCase(Locale.ROOT)));
                query.distinct(true);
            }
            if (hasText(role)) {
                Join<Customer, String> roles = root.join("roles");
                p.add(cb.equal(roles, role.trim().toUpperCase(Locale.ROOT)));
                query.distinct(true);
            }
            if (hasText(q)) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("displayName")), like),
                        cb.like(cb.lower(root.get("firstName")), like),
                        cb.like(cb.lower(root.get("lastName")), like),
                        cb.like(cb.lower(root.get("legalName")), like),
                        cb.like(cb.lower(root.get("customerCode")), like),
                        cb.like(cb.lower(root.get("gstin")), like),
                        cb.like(cb.lower(root.get("email")), like),
                        cb.like(root.get("mobileNo"), "%" + q.trim() + "%")));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
