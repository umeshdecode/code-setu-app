package com.cargosetu.customer.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.dtos.ShiftingDTO;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.mapper.ShiftingMapper;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class ShiftingService {

    private final ShiftingRepository shiftingRepository;
    private final ShiftingMapper shiftingMapper;
    private final CustomerRepository customerRepository; // To link shifting to a customer
    private final CustomerProfileService customerProfileService;

    public ShiftingService(ShiftingRepository shiftingRepository,
                           ShiftingMapper shiftingMapper,
                           CustomerRepository customerRepository,
                           CustomerProfileService customerProfileService) {
        this.shiftingRepository = shiftingRepository;
        this.shiftingMapper = shiftingMapper;
        this.customerRepository = customerRepository;
        this.customerProfileService = customerProfileService;
    }

    @Transactional
    public GenericDataDTO createShifting(ShiftingDTO shiftingDTO) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (shiftingDTO.getCustomerId() == null) {
                response.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
                response.setResponseMessege("Customer ID is required for shifting.");
                return response;
            }

            Optional<Customer> customerOptional = customerRepository.findById(shiftingDTO.getCustomerId());
            if (customerOptional.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Customer not found with ID: " + shiftingDTO.getCustomerId());
                return response;
            }
            SecurityUtils.verifyCompanyAccess(customerOptional.get().getCompanyId());

            // staffId/companyId are audit fields here, not an access gate: any staff in the
            // company can create/view/update a shifting (see getAllShiftings' company-wide list).
            var currentUser = SecurityUtils.getAuthenticatedUser();

            Shifting shifting = shiftingMapper.toEntity(shiftingDTO);
            shifting.setStaffId(currentUser.getStaffId());
            shifting.setCompanyId(currentUser.getCompanyId());
            shifting.setCustomer(customerOptional.get()); // Link the shifting to the customer
            String shiftingError = customerProfileService.normalizeShifting(shifting);
            if (shiftingError != null) {
                response.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
                response.setResponseMessege(shiftingError);
                return response;
            }

            Shifting savedShifting = shiftingRepository.save(shifting);
            response.setResponseCode(CommonStatusCode.CREATED);
            response.setResponseMessege("Shifting created successfully!");
            response.setData(shiftingMapper.toDto(savedShifting));

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error creating shifting: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while creating the shifting.");
        }
        return response;
    }

    public GenericDataDTO getShifting(Long shiftId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Optional<Shifting> shiftingOptional = shiftingRepository.findById(shiftId);
            if (shiftingOptional.isPresent()) {
                SecurityUtils.verifyCompanyAccess(shiftingOptional.get().getCompanyId());
                response.setResponseCode(CommonStatusCode.SUCCESS);
                response.setResponseMessege("Shifting found successfully!");
                response.setData(shiftingMapper.toDto(shiftingOptional.get()));
            } else {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Shifting not found with ID: " + shiftId);
            }
        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error getting shifting with ID {}: {}", shiftId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while retrieving the shifting.");
        }
        return response;
    }

    @Transactional
    public GenericDataDTO updateShifting(ShiftingDTO shiftingDTO) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (shiftingDTO.getShiftingId() == null) {
                response.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
                response.setResponseMessege("Shifting ID is required for update.");
                return response;
            }

            Optional<Shifting> existingShiftingOptional = shiftingRepository.findById(shiftingDTO.getShiftingId());
            if (existingShiftingOptional.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Shifting not found with ID: " + shiftingDTO.getShiftingId());
                return response;
            }

            Shifting existingShifting = existingShiftingOptional.get();
            SecurityUtils.verifyCompanyAccess(existingShifting.getCompanyId());

            // Update customer if changed
            if (shiftingDTO.getCustomerId() != null && !Objects.equals(existingShifting.getCustomer().getCustomerId(), shiftingDTO.getCustomerId())) {
                Optional<Customer> customerOptional = customerRepository.findById(shiftingDTO.getCustomerId());
                if (customerOptional.isEmpty()) {
                    response.setResponseCode(CommonStatusCode.NOT_FOUND);
                    response.setResponseMessege("Customer not found with ID: " + shiftingDTO.getCustomerId());
                    return response;
                }
                SecurityUtils.verifyCompanyAccess(customerOptional.get().getCompanyId());
                existingShifting.setCustomer(customerOptional.get());
            }

            // Use mapper to update properties. Assuming BaseUpdateMapper has updateFromDto
            // If not, you'd manually copy properties or re-map and set ID.
            // For now, let's manually copy for clarity if updateFromDto is not explicitly defined here.
            // A better approach would be to implement updateFromDto in BaseUpdateMapper and use it.
            Shifting updatedShifting = shiftingMapper.toEntity(shiftingDTO);
            updatedShifting.setShiftingId(existingShifting.getShiftingId()); // Ensure ID is preserved for update

            // Copy properties from updatedShifting to existingShifting
            existingShifting.setShiftCompleted(updatedShifting.isShiftCompleted());
            existingShifting.setShiftFromCity(updatedShifting.getShiftFromCity());
            existingShifting.setShiftToCity(updatedShifting.getShiftToCity());
            existingShifting.setToAddress(updatedShifting.getToAddress());
            existingShifting.setFromAddress(updatedShifting.getFromAddress());
            existingShifting.setShiftingType(updatedShifting.getShiftingType());
            existingShifting.setShiftingStartDate(updatedShifting.getShiftingStartDate());
            existingShifting.setShiftReachedDate(updatedShifting.getShiftReachedDate());
            existingShifting.setShiftCompletedBy(updatedShifting.getShiftCompletedBy());
            existingShifting.setShiftCompletedById(updatedShifting.getShiftCompletedById());
            // Assuming charges are handled by ChargesMapper within ShiftingMapper
            existingShifting.setCharge(updatedShifting.getCharge());
            existingShifting.setTokenMoney(updatedShifting.getTokenMoney());
            existingShifting.setFromFloor(updatedShifting.getFromFloor());
            existingShifting.setToFloor(updatedShifting.getToFloor());
            existingShifting.setFromLift(updatedShifting.getFromLift());
            existingShifting.setToLift(updatedShifting.getToLift());
            existingShifting.setFromPincode(updatedShifting.getFromPincode());
            existingShifting.setToPincode(updatedShifting.getToPincode());
            existingShifting.setFromState(updatedShifting.getFromState());
            existingShifting.setToState(updatedShifting.getToState());
            existingShifting.setSurveyDate(updatedShifting.getSurveyDate());
            existingShifting.setFromArea(updatedShifting.getFromArea());
            existingShifting.setToArea(updatedShifting.getToArea());
            existingShifting.setFromCountry(updatedShifting.getFromCountry());
            existingShifting.setToCountry(updatedShifting.getToCountry());
            String shiftingError = customerProfileService.normalizeShifting(existingShifting);
            if (shiftingError != null) {
                org.springframework.transaction.interceptor.TransactionAspectSupport
                        .currentTransactionStatus().setRollbackOnly();
                response.setResponseCode(CommonStatusCode.VALIDATION_ERROR);
                response.setResponseMessege(shiftingError);
                return response;
            }


            Shifting savedShifting = shiftingRepository.save(existingShifting);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Shifting updated successfully!");
            response.setData(shiftingMapper.toDto(savedShifting));

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error updating shifting with ID {}: {}", shiftingDTO.getShiftingId(), e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while updating the shifting.");
        }
        return response;
    }

    public GenericDataDTO getAllShiftings(LoggedInUser user, int pageNumber, int pageSize) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Pageable pageable = PageRequest.of(pageNumber, pageSize);
            Page<Shifting> shiftings = null;
            if(Objects.equals(user.getStaffId(),1)){
                shiftings = shiftingRepository.findAllByOrderByShiftingIdDesc(pageable);
            }else {
                shiftings = shiftingRepository.findAllByCompanyIdOrderByShiftingIdDesc(user.getCompanyId(),pageable);
            }

            if (shiftings.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("No shiftings found");
                return response;
            }

            Page<ShiftingDTO> shiftingDTOs = shiftings.map(shiftingMapper::toDto);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Shiftings fetched successfully!");
            response.setData(shiftingDTOs);

        } catch (Exception e) {
            log.error("Error fetching all shiftings: {}", e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while fetching shiftings.");
        }
        return response;
    }

    public GenericDataDTO getShiftingsByCustomerId(Long customerId, int pageNumber, int pageSize) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Customer customer = customerRepository.findById(customerId).orElse(null);
            if (customer == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Customer not found with ID: " + customerId);
                return response;
            }
            SecurityUtils.verifyCompanyAccess(customer.getCompanyId());

            Pageable pageable = PageRequest.of(pageNumber, pageSize);
            Page<Shifting> shiftings = shiftingRepository.findByCustomer_CustomerIdOrderByShiftingIdDesc(customerId, pageable);

            if (shiftings.isEmpty()) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("No shiftings found for customer: " + customerId);
                return response;
            }

            Page<ShiftingDTO> shiftingDTOs = shiftings.map(shiftingMapper::toDto);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Shiftings fetched successfully!");
            response.setData(shiftingDTOs);

        } catch (ForbiddenAccessException e) {
            response.setResponseCode(CommonStatusCode.FORBIDDEN);
            response.setResponseMessege(e.getMessage());
        } catch (Exception e) {
            log.error("Error fetching shiftings for customer {}: {}", customerId, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while fetching shiftings.");
        }
        return response;
    }

    public GenericDataDTO searchShiftings(LoggedInUser user, String query, int pageNumber, int pageSize) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Pageable pageable = PageRequest.of(pageNumber, pageSize);
            Page<Shifting> shiftings;
            if (Objects.equals(user.getStaffId(), 1)) {
                shiftings = shiftingRepository.searchShiftings(query, pageable);
            } else {
                if (user.getCompanyId() == null) {
                    response.setResponseCode(CommonStatusCode.NOT_FOUND);
                    response.setResponseMessege("Please Create your Company");
                    return response;
                }
                shiftings = shiftingRepository.searchShiftingsByCompanyId(user.getCompanyId(), query, pageable);
            }

            Page<ShiftingDTO> shiftingDTOs = shiftings.map(shiftingMapper::toDto);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Shiftings fetched successfully!");
            response.setData(shiftingDTOs);

        } catch (Exception e) {
            log.error("Error searching shiftings with query '{}': {}", query, e.getMessage(), e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("An unexpected error occurred while searching shiftings.");
        }
        return response;
    }
}