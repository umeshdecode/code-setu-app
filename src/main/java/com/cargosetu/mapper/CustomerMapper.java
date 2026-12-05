package com.cargosetu.mapper;

import com.cargosetu.config.GlobalMapperConfig;
import com.cargosetu.customer.dtos.CustomerAddressDTO;
import com.cargosetu.customer.dtos.CustomerDTO;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.mapper.base.BaseUpdateMapper;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(config = GlobalMapperConfig.class,uses = ShiftingMapper.class)
public interface CustomerMapper extends BaseUpdateMapper<CustomerDTO, Customer> {

    /** The service links each address to its customer after mapping. */
    @Mapping(target = "customer", ignore = true)
    CustomerAddress toAddressEntity(CustomerAddressDTO dto);

    CustomerAddressDTO toAddressDto(CustomerAddress entity);

    @AfterMapping
    default void calculateCustomerShiftCompleted(Customer entity, @MappingTarget CustomerDTO dto) {
        if (entity != null && entity.getShiftings() != null && !entity.getShiftings().isEmpty()) {
            boolean allCompleted = entity.getShiftings().stream()
                    .allMatch(s -> s != null && s.isShiftCompleted());
            dto.setShiftCompleted(allCompleted);
        } else {
            dto.setShiftCompleted(false);
        }
    }
}
