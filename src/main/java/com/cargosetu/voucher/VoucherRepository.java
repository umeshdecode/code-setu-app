package com.cargosetu.voucher;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VoucherRepository extends JpaRepository<Voucher, Long>, JpaSpecificationExecutor<Voucher> {
    Optional<Voucher> findByUuid(String uuid);

    List<Voucher> findByCompanyIdAndVoucherIdIn(Integer companyId, Collection<Long> ids);

    List<Voucher> findByCompanyIdAndStatusAndChallanIdOrderByVoucherDateAscVoucherIdAsc(Integer companyId, String status, Long challanId);

    List<Voucher> findByCompanyIdAndStatusAndLrIdInOrderByVoucherDateAscVoucherIdAsc(Integer companyId, String status, Collection<Long> lrIds);
}
