package com.cargosetu.customer.repository;

import com.cargosetu.customer.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, Long>, JpaSpecificationExecutor<Customer> {
    int countCustomersByCustomerId(Long customerId);

    /** Message language (EN / HI) the customer chose; empty when unknown or not set. */
    @org.springframework.data.jpa.repository.Query("select c.preferredLanguage from Customer c where c.customerId = :id")
    Optional<String> preferredLanguageOf(@org.springframework.data.repository.query.Param("id") Long id);

    Optional<Customer> findByUuidAndIsDelete(String uuid,boolean isDelete);

    Optional<Customer> findByCustomerIdAndIsDelete(Long customerId, boolean isDelete);

    Page<Customer> findByIsDelete(boolean isDelete, Pageable pageable);

    Page<Customer> findByIsDeleteOrderByCustomerIdDesc(Boolean isDelete, Pageable pageable);
    Page<Customer> findByCompanyIdAndIsDeleteOrderByCustomerIdDesc(Integer customerId, Boolean isDelete, Pageable pageable);
    Optional<Customer> findByMobileNoAndIsDelete(String mobileNo, boolean isDelete);

    long countByCompanyIdAndGstinAndIsDeleteFalse(Integer companyId, String gstin);

    long countByCompanyIdAndGstinAndIsDeleteFalseAndCustomerIdNot(Integer companyId, String gstin, Long customerId);

    List<Customer> findTop5ByCompanyIdAndMobileCountryCodeAndMobileNoAndIsDeleteFalse(
            Integer companyId, String mobileCountryCode, String mobileNo);

    /** Customers whose phones are not yet split into dial code + number (one-time backfill). */
    List<Customer> findByMobileCountryCodeIsNullAndMobileNoIsNotNullOrderByCustomerIdAsc();

    List<Customer> findTop5ByCompanyIdAndGstinAndIsDeleteFalse(Integer companyId, String gstin);

    /** Customers still without a code, oldest first, for the one-time backfill. */
    List<Customer> findByCustomerCodeIsNullAndCompanyIdIsNotNullOrderByCustomerIdAsc();
}
