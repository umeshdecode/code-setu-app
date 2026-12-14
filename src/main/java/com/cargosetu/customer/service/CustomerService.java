package com.cargosetu.customer.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.dtos.CustomerAddressDTO;
import com.cargosetu.customer.dtos.CustomerDTO;
import com.cargosetu.customer.dtos.CustomerUpdateDto;
import com.cargosetu.customer.dtos.ShiftingDTO;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.customer.entity.ExtraCharges;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.customer.repository.CustomerSpecifications;
import com.cargosetu.dto.ValidationResponse;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.mapper.CustomerMapper;
import com.cargosetu.mapper.ShiftingMapper;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.SecurityUtils;
import com.cargosetu.utils.UUIDGenerator;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import com.cargosetu.notification.event.GenericNotificationEvent;
import com.cargosetu.notification.model.NotificationChannel;
import com.cargosetu.notification.model.NotificationEventType;
import java.util.Map;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
public class CustomerService {

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private ShiftingMapper shiftingMapper;

    @Autowired
    private ShiftingRepository shiftingRepository;

    @Autowired
    private CustomerProfileService customerProfileService;

    @Autowired
    private DocumentNumberService documentNumberService;

    @Autowired
    private com.cargosetu.service.PhoneNumberService phoneNumberService;

    /** Mobile with its dial code, e.g. +919876543210, for SMS. */
    static String fullMobile(Customer c) {
        if (c.getMobileNo() == null || c.getMobileNo().isBlank()) return "";
        return (c.getMobileCountryCode() != null ? c.getMobileCountryCode() : "") + c.getMobileNo();
    }

    /** Name to show for a customer: display name, else first + last name. */
    static String nameOf(Customer c) {
        if (c.getDisplayName() != null && !c.getDisplayName().isBlank()) return c.getDisplayName();
        return ((c.getFirstName() != null ? c.getFirstName() : "") + " "
                + (c.getLastName() != null ? c.getLastName() : "")).trim();
    }

    /** Validation error inside an update: rolls back the changes already copied onto the loaded customer. */
    private static GenericDataDTO rejectUpdate(String message) {
        org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return validationError(message);
    }

    /** Copies the party-profile fields of an update; null means "leave unchanged". */
    private void copyProfile(CustomerDTO d, Customer c) {
        if (d.getCustomerType() != null) c.setCustomerType(d.getCustomerType());
        if (d.getPreferredLanguage() != null) c.setPreferredLanguage(d.getPreferredLanguage().isBlank() ? null : d.getPreferredLanguage().trim().toUpperCase());
        if (d.getDisplayName() != null) c.setDisplayName(d.getDisplayName());
        if (d.getLegalName() != null) c.setLegalName(d.getLegalName());
        if (d.getGstin() != null) c.setGstin(d.getGstin());
        if (d.getPan() != null) c.setPan(d.getPan());
        if (d.getContactPerson() != null) c.setContactPerson(d.getContactPerson());
        if (d.getBillingAddress() != null) c.setBillingAddress(d.getBillingAddress());
        if (d.getBillingCity() != null) c.setBillingCity(d.getBillingCity());
        if (d.getBillingState() != null) c.setBillingState(d.getBillingState());
        if (d.getBillingPincode() != null) c.setBillingPincode(d.getBillingPincode());
        if (d.getCreditDays() != null) c.setCreditDays(d.getCreditDays());
        if (d.getCreditLimit() != null) c.setCreditLimit(d.getCreditLimit());
        if (d.getDefaultLrPaymentTerm() != null) c.setDefaultLrPaymentTerm(d.getDefaultLrPaymentTerm());
        if (d.getNotes() != null) c.setNotes(d.getNotes());
        if (d.getRoles() != null) {
            c.getRoles().clear();
            c.getRoles().addAll(d.getRoles());
        }
        if (d.getTags() != null) {
            c.getTags().clear();
            c.getTags().addAll(d.getTags());
        }
        if (d.getAddresses() != null) {
            mergeAddresses(d.getAddresses(), c);
        }
    }

    /** Updates addresses that keep their id, adds new ones and removes the ones left out. */
    private void mergeAddresses(List<CustomerAddressDTO> incoming, Customer c) {
        Map<Long, CustomerAddress> existing = new HashMap<>();
        for (CustomerAddress a : c.getAddresses()) {
            if (a.getAddressId() != null) existing.put(a.getAddressId(), a);
        }
        List<CustomerAddress> result = new ArrayList<>();
        for (CustomerAddressDTO dto : incoming) {
            CustomerAddress a = dto.getAddressId() != null ? existing.get(dto.getAddressId()) : null;
            if (a == null) {
                a = customerMapper.toAddressEntity(dto);
                a.setAddressId(null);
            } else {
                a.setLabel(dto.getLabel());
                a.setContactPerson(dto.getContactPerson());
                a.setContactNo(dto.getContactNo());
                a.setContactCountryCode(dto.getContactCountryCode());
                a.setAddress(dto.getAddress());
                a.setCity(dto.getCity());
                a.setState(dto.getState());
                a.setPincode(dto.getPincode());
                a.setGstin(dto.getGstin());
                a.setDefaultBilling(dto.getDefaultBilling());
                a.setDefaultDelivery(dto.getDefaultDelivery());
            }
            a.setCustomer(c);
            result.add(a);
        }
        c.getAddresses().clear();
        c.getAddresses().addAll(result);
    }

    /**
     * Customers of the company that already use this mobile number or GSTIN. A matching
     * mobile is only a warning (families and brokers share phones); a matching GSTIN blocks saving.
     */
    public GenericDataDTO checkDuplicate(LoggedInUser user, String mobileCode, String mobile, String gstin,
                                         Long excludeCustomerId) {
        GenericDataDTO response = new GenericDataDTO();
        Integer companyId = user.getCompanyId();
        if (companyId == null) {
            response.setResponseCode(CommonStatusCode.NOT_FOUND);
            response.setResponseMessege("Please Create your Company");
            return response;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        List<Map<String, Object>> mobileMatches = new ArrayList<>();
        com.cargosetu.service.PhoneNumberService.Phone phone = phoneNumberService.split(mobileCode, mobile);
        if (phone != null) {
            for (Customer c : customerRepository.findTop5ByCompanyIdAndMobileCountryCodeAndMobileNoAndIsDeleteFalse(
                    companyId, phone.countryCode(), phone.number())) {
                if (!c.getCustomerId().equals(excludeCustomerId)) mobileMatches.add(summary(c));
            }
        }
        List<Map<String, Object>> gstinMatches = new ArrayList<>();
        if (gstin != null && !gstin.isBlank()) {
            for (Customer c : customerRepository.findTop5ByCompanyIdAndGstinAndIsDeleteFalse(
                    companyId, gstin.trim().toUpperCase())) {
                if (!c.getCustomerId().equals(excludeCustomerId)) gstinMatches.add(summary(c));
            }
        }
        data.put("mobileMatches", mobileMatches);
        data.put("gstinMatches", gstinMatches);
        data.put("blocked", !gstinMatches.isEmpty());
        response.setData(data);
        response.setResponseCode(CommonStatusCode.SUCCESS);
        response.setResponseMessege(CommonStatusCode.MSG_SUCCESS);
        return response;
    }

    private static Map<String, Object> summary(Customer c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customerId", c.getCustomerId());
        m.put("uuid", c.getUuid());
        m.put("customerCode", c.getCustomerCode());
        m.put("displayName", nameOf(c));
        m.put("mobileNo", c.getMobileNo());
        m.put("mobileCountryCode", c.getMobileCountryCode());
        m.put("gstin", c.getGstin());
        return m;
    }

    private static GenericDataDTO validationError(String message) {
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
        dto.setResponseMessege(message);
        return dto;
    }

    public ValidationResponse validateCustomerCreateRequest(CustomerDTO customerDTO) {
        ValidationResponse validationResponse = new ValidationResponse(true, CommonStatusCode.MSG_VALIDATION_SUCCESS);
        if(Objects.isNull(customerDTO)) return  new ValidationResponse(false, "Invalid Request!!");
        // Name, GSTIN and option checks depend on the customer type: see CustomerProfileService.
        return validationResponse;
    }

    @Transactional
    public GenericDataDTO createCustomer(LoggedInUser user, CustomerDTO customerDTO) {
        GenericDataDTO genericDataDTO = new GenericDataDTO();
        log.info("Creating customer with firstName={}, lastName={}, email={}, companyId={}",
                customerDTO.getFirstName(), customerDTO.getLastName(),
                customerDTO.getEmail(), customerDTO.getCompanyId());

        Customer customer = customerMapper.toEntity(customerDTO);
        String generatedUUID = UUIDGenerator.generate();
        customer.setUuid(generatedUUID);
        customer.setIsDelete(false);
        customer.setCompanyId(user.getCompanyId() != null ? user.getCompanyId() : ApplicationUtils.getCurrentCompanyId());
        customer.setCustomerCode(null); // assigned below, never taken from the request
        if (customer.getRoles() == null) customer.setRoles(new LinkedHashSet<>());
        if (customer.getTags() == null) customer.setTags(new LinkedHashSet<>());
        if (customer.getAddresses() == null) customer.setAddresses(new ArrayList<>());

        String profileError = customerProfileService.normalize(customer, customer.getCompanyId());
        if (profileError != null) {
            log.warn("Customer create rejected: {}", profileError);
            return validationError(profileError);
        }
        if (customer.getCompanyId() != null) {
            customer.setCustomerCode(documentNumberService.nextCustomerCode(customer.getCompanyId(), nameOf(customer)));
        }

        // Link shiftings to customer and ensure charges cascade properly
        if (customer.getShiftings() != null) {
            log.debug("Customer has {} shifting(s) to create", customer.getShiftings().size());
            for (int i = 0; i < customer.getShiftings().size(); i++) {
                Shifting shifting = customer.getShiftings().get(i);
                shifting.setCompanyId(customer.getCompanyId());
                shifting.setCustomer(customer);
                boolean isCompleted = shifting.isShiftCompleted();
                if (customerDTO.getShiftings() != null && i < customerDTO.getShiftings().size()) {
                    isCompleted = isCompleted || customerDTO.getShiftings().get(i).isShiftCompleted();
                }
                if (customerDTO.isShiftCompleted() && customer.getShiftings().size() == 1) {
                    isCompleted = true;
                }
                shifting.setShiftCompleted(isCompleted);

                if (shifting.getCharge() != null) {
                    if (shifting.getCharge().getExtraCharges() != null) {
                        List<ExtraCharges> uniqueExtras = new ArrayList<>();
                        for (ExtraCharges ec : shifting.getCharge().getExtraCharges()) {
                            boolean isDup = uniqueExtras.stream().anyMatch(u ->
                                (ec.getExtraChargesId() != null && ec.getExtraChargesId().equals(u.getExtraChargesId())) ||
                                (Objects.equals(u.getChargeName(), ec.getChargeName()) &&
                                 Objects.equals(u.getChargeValue(), ec.getChargeValue()))
                            );
                            if (!isDup) {
                                uniqueExtras.add(ec);
                            }
                        }
                        shifting.getCharge().setExtraCharges(uniqueExtras);
                    }
                    log.debug("Shifting has charges with {} extra charge(s)",
                            shifting.getCharge().getExtraCharges() != null
                                    ? shifting.getCharge().getExtraCharges().size() : 0);
                }
            }
        }

        customer = customerRepository.save(customer);
        log.info("Customer saved with customerId={}, uuid={}", customer.getCustomerId(), customer.getUuid());

        if(Objects.nonNull(customer.getCustomerId())) {

            genericDataDTO.setResponseMessege("customer created successfully!");
            genericDataDTO.setResponseCode(CommonStatusCode.CREATED);
            genericDataDTO.setData(customerMapper.toDto(customer));

            // Publish generic events for email and SMS notification
            Map<String, Object> variables = Map.of(
                "customerId", customer.getCustomerId(),
                "email", customer.getEmail() != null ? customer.getEmail() : "",
                "name", nameOf(customer),
                "mobileNo", customer.getMobileNo() != null ? customer.getMobileNo() : ""
            );
            if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
                log.debug("Publishing EMAIL notification for customer creation, email={}", customer.getEmail());
                eventPublisher.publishEvent(new GenericNotificationEvent(
                    NotificationEventType.CUSTOMER_CREATED,
                    List.of(customer.getEmail()),
                    NotificationChannel.EMAIL,
                    variables,
                    customer.getPreferredLanguage()
                ));
            }
            if (customer.getMobileNo() != null && !customer.getMobileNo().isBlank()) {
                log.debug("Publishing SMS notification for customer creation, mobileNo={}", customer.getMobileNo());
                eventPublisher.publishEvent(new GenericNotificationEvent(
                    NotificationEventType.CUSTOMER_CREATED,
                    List.of(fullMobile(customer)),
                    NotificationChannel.SMS,
                    variables,
                    customer.getPreferredLanguage()
                ));
            }
        }else  {
            log.warn("Customer save returned null customerId");
            genericDataDTO.setResponseMessege("customer not created!");
            genericDataDTO.setResponseCode(CommonStatusCode.FAIL);
        }
        return genericDataDTO;
    }


    public ValidationResponse validateCustomerUpdateRequest(CustomerDTO customerDTO) {
        ValidationResponse validationResponse = new ValidationResponse(true, CommonStatusCode.MSG_VALIDATION_SUCCESS);
        if(Objects.isNull(customerDTO)) return  new ValidationResponse(false, "Invalid Request!!");
        if(customerDTO.getCustomerId() == null) return new ValidationResponse(false, "customerId is required!!");
        if(customerDTO.getCustomerId() != null){
            int count = customerRepository.countCustomersByCustomerId(customerDTO.getCustomerId());
            if(count <= 0){
                return new ValidationResponse(false, "Invalid customer");
            }
        }
        return validationResponse;
    }

    @Transactional
    public GenericDataDTO updateCustomer(CustomerDTO customerDTO) {
        GenericDataDTO updateResponse = new GenericDataDTO();
        log.info("Updating customer with customerId={}", customerDTO.getCustomerId());

        try {
            Optional<Customer> dbCust = customerRepository.findByCustomerIdAndIsDelete(customerDTO.getCustomerId(),false);
            if(dbCust.isPresent()) {
                Customer customer = dbCust.get();
                SecurityUtils.verifyCompanyAccess(customer.getCompanyId());
                log.debug("Found existing customer with customerId={}, uuid={}",
                        customer.getCustomerId(), customer.getUuid());

                if (customerDTO.getFirstName() != null) customer.setFirstName(customerDTO.getFirstName());
                if (customerDTO.getLastName() != null) customer.setLastName(customerDTO.getLastName());
                if (customerDTO.getEmail() != null) customer.setEmail(customerDTO.getEmail());
                if (customerDTO.getMobileNo() != null) {
                    customer.setMobileNo(customerDTO.getMobileNo());
                    customer.setMobileCountryCode(customerDTO.getMobileCountryCode());
                }
                if (customerDTO.getAlternateMobileNo() != null) {
                    customer.setAlternateMobileNo(customerDTO.getAlternateMobileNo());
                    customer.setAlternateMobileCountryCode(customerDTO.getAlternateMobileCountryCode());
                }
                if (customerDTO.getWorkEmail() != null) customer.setWorkEmail(customerDTO.getWorkEmail());
                copyProfile(customerDTO, customer);

                String profileError = customerProfileService.normalize(customer, customer.getCompanyId());
                if (profileError != null) {
                    log.warn("Customer update rejected: {}", profileError);
                    return rejectUpdate(profileError);
                }
                if (customer.getCustomerCode() == null && customer.getCompanyId() != null) {
                    customer.setCustomerCode(documentNumberService.nextCustomerCode(customer.getCompanyId(), nameOf(customer)));
                }

                List<ShiftingDTO> shiftings = customerDTO.getShiftings();
                if (shiftings != null && !shiftings.isEmpty()) {
                    log.debug("Updating {} shifting(s) for customer", shiftings.size());
                    List<Shifting> list = new ArrayList<>(shiftings.stream()
                            .map(shiftingMapper::toEntity)
                            .toList());

                    // Link each shifting back to the customer and ensure completion status is set accurately
                    for (int i = 0; i < list.size(); i++) {
                        Shifting shifting = list.get(i);
                        String shiftingError = customerProfileService.normalizeShifting(shifting);
                        if (shiftingError != null) {
                            return rejectUpdate(shiftingError);
                        }
                        shifting.setCustomer(customer);
                        shifting.setCompanyId(customer.getCompanyId());
                        boolean shiftCompleted = shiftings.get(i).isShiftCompleted()
                                || (customerDTO.isShiftCompleted() && list.size() == 1);
                        shifting.setShiftCompleted(shiftCompleted);

                        // Deduplicate extra charges on update
                        if (shifting.getCharge() != null && shifting.getCharge().getExtraCharges() != null) {
                            List<ExtraCharges> uniqueExtras = new ArrayList<>();
                            for (ExtraCharges ec : shifting.getCharge().getExtraCharges()) {
                                boolean isDup = uniqueExtras.stream().anyMatch(u ->
                                    (ec.getExtraChargesId() != null && ec.getExtraChargesId().equals(u.getExtraChargesId())) ||
                                    (Objects.equals(u.getChargeName(), ec.getChargeName()) &&
                                     Objects.equals(u.getChargeValue(), ec.getChargeValue()))
                                );
                                if (!isDup) {
                                    uniqueExtras.add(ec);
                                }
                            }
                            shifting.getCharge().setExtraCharges(uniqueExtras);
                        }
                    }

                    List<Shifting> savedShiftings = shiftingRepository.saveAll(list);
                    customer.setShiftings(savedShiftings);
                } else if (customerDTO.isShiftCompleted()) {
                    if (customer.getShiftings() != null && !customer.getShiftings().isEmpty()) {
                        for (Shifting s : customer.getShiftings()) {
                            s.setShiftCompleted(true);
                        }
                        shiftingRepository.saveAll(customer.getShiftings());
                    }
                }

                customer = customerRepository.save(customer);
                log.info("Customer updated successfully with customerId={}", customer.getCustomerId());

                updateResponse.setData(customerMapper.toDto(customer));
                updateResponse.setResponseCode(CommonStatusCode.SUCCESS);
                updateResponse.setResponseMessege("customer updated successfully!");

                Map<String, Object> variables = Map.of(
                    "customerId", customer.getCustomerId(),
                    "email", customer.getEmail() != null ? customer.getEmail() : "",
                    "name", nameOf(customer),
                    "mobileNo", customer.getMobileNo() != null ? customer.getMobileNo() : ""
                );
                if (customer.getEmail() != null && !customer.getEmail().isBlank()) {
                    log.debug("Publishing EMAIL notification for customer update, email={}", customer.getEmail());
                    eventPublisher.publishEvent(new GenericNotificationEvent(
                        NotificationEventType.CUSTOMER_UPDATED,
                        List.of(customer.getEmail()),
                        NotificationChannel.EMAIL,
                        variables,
                        customer.getPreferredLanguage()
                    ));
                }
            }else {
                log.warn("Customer not found for update, customerId={}", customerDTO.getCustomerId());
                updateResponse.setResponseCode(CommonStatusCode.NOT_FOUND);
                updateResponse.setResponseMessege("Customer not found");
            }
        } catch (ForbiddenAccessException e) {
            updateResponse.setResponseCode(CommonStatusCode.FORBIDDEN);
            updateResponse.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error while updating customer customerId={}: {}", customerDTO.getCustomerId(), e.getMessage(), e);
            updateResponse.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            updateResponse.setResponseMessege("An error occurred while updating customer");
            updateResponse.setErrors(new Object[]{e.getMessage()});
        }
        return updateResponse;
    }

    public GenericDataDTO deleteCustomer(CustomerUpdateDto deleteDto) {
        GenericDataDTO deleteResponse = new GenericDataDTO();
        if(Objects.isNull(deleteDto.getCustomerId())) {
            deleteResponse.setResponseCode(CommonStatusCode.FAIL);
            deleteResponse.setResponseMessege("something went wrong");
            return deleteResponse;
        }
        log.info("Deleting customer with uuid={}", deleteDto.getUuid());
        try {
            Optional<Customer> customer = customerRepository.findByUuidAndIsDelete(deleteDto.getUuid(),false);
            if(customer.isPresent()){
                SecurityUtils.verifyCompanyAccess(customer.get().getCompanyId());
                customer.get().setIsDelete(true);
                customerRepository.save(customer.get());
                log.info("Customer soft-deleted, uuid={}", deleteDto.getUuid());
                deleteResponse.setResponseCode(CommonStatusCode.SUCCESS);
                deleteResponse.setResponseMessege(CommonStatusCode.MSG_DELETED);
            }else {
                log.warn("Customer not found for delete, uuid={}", deleteDto.getUuid());
                deleteResponse.setResponseCode(CommonStatusCode.FAIL);
                deleteResponse.setResponseMessege(CommonStatusCode.MSG_INTERNAL_SERVER_ERROR);
            }
        } catch (ForbiddenAccessException e) {
            deleteResponse.setResponseCode(CommonStatusCode.FORBIDDEN);
            deleteResponse.setResponseMessege(e.getMessage());
        }
        return deleteResponse;
    }

    public GenericDataDTO getCustomer(String uuid) {
        GenericDataDTO customerResponse = new GenericDataDTO();
        log.info("Fetching customer by uuid={}", uuid);
        try {
            Optional<Customer> customer = customerRepository.findByUuidAndIsDelete(uuid,false);
            if(customer.isPresent()) {
                SecurityUtils.verifyCompanyAccess(customer.get().getCompanyId());
                CustomerDTO customerDTO = customerMapper.toDto(customer.get());
                customerResponse.setData(customerDTO);
                customerResponse.setResponseCode(CommonStatusCode.SUCCESS);
                customerResponse.setResponseMessege("Customer found successfully!");
            }else {
                log.warn("Customer not found, uuid={}", uuid);
                customerResponse.setResponseCode(CommonStatusCode.SUCCESS);
                customerResponse.setResponseMessege("Customer not found!");
            }
        } catch (ForbiddenAccessException e) {
            customerResponse.setResponseCode(CommonStatusCode.FORBIDDEN);
            customerResponse.setResponseMessege(e.getMessage());
        }
        return customerResponse;
    }

    public GenericDataDTO getAllCustomer(LoggedInUser user,Integer pageNumber, Integer pageSize) {
        return getAllCustomer(user, pageNumber, pageSize, null, null, null, null);
    }

    /** Customer list with optional filters by type, tag, role and a search text. */
    public GenericDataDTO getAllCustomer(LoggedInUser user, Integer pageNumber, Integer pageSize,
                                         String type, String tag, String role, String q) {
        GenericDataDTO response = new GenericDataDTO();
        Page<Customer> customers = null;
        try {
            log.info("Fetching all customers, page={}, size={}, staffId={}, companyId={}",
                    pageNumber, pageSize, user.getStaffId(), user.getCompanyId());
            Pageable pageable = PageRequest.of(pageNumber, pageSize, Sort.by(Sort.Direction.DESC, "customerId"));

            Integer companyFilter;
            if(user.getStaffId() != null && user.getStaffId() == 1){
                companyFilter = null; // super admin sees every company
            }else{
                if(user.getCompanyId() == null){
                    response.setResponseCode(CommonStatusCode.NOT_FOUND);
                    response.setResponseMessege("Please Create your Company");
                    return response;
                }
                companyFilter = user.getCompanyId();
            }
            customers = customerRepository.findAll(
                    CustomerSpecifications.filter(companyFilter, type, tag, role, q), pageable);


            if (customers.isEmpty()) {
                log.warn("No customers found in database");
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege(CommonStatusCode.MSG_NOT_FOUND);
                return response;
            }

            Page<CustomerDTO> customerDTOs = customers.map(customerMapper::toDto);

            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege(CommonStatusCode.MSG_SUCCESS);
            // Returning the Page object preserves pagination metadata
            response.setData(customerDTOs);

        } catch (DataAccessException dae) {
            // Database-related issues
            log.error("Database error while fetching customers", dae);

            response.setResponseCode(CommonStatusCode.FAIL);
            response.setResponseMessege("Database error occurred while fetching customers");

        } catch (Exception e) {
            // Anything unexpected
            log.error("Unexpected error while fetching customers", e);

            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Internal server error");
        }

        return response;
    }
}
