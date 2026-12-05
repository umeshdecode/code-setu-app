package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.marketplace.dto.DisputeRequest;
import com.cargosetu.marketplace.dto.DisputeUpdateRequest;
import com.cargosetu.marketplace.entity.Dispute;
import com.cargosetu.marketplace.entity.DisputeEvidence;
import com.cargosetu.marketplace.entity.MarketplaceBooking;
import com.cargosetu.marketplace.mapper.DisputeMapper;
import com.cargosetu.marketplace.repository.DisputeEvidenceRepository;
import com.cargosetu.marketplace.repository.DisputeRepository;
import com.cargosetu.marketplace.repository.MarketplaceBookingRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class DisputeService {

    private final DisputeRepository disputeRepository;
    private final DisputeEvidenceRepository evidenceRepository;
    private final DisputeMapper disputeMapper;
    private final MarketplaceAuditService auditService;
    private final MarketplaceBookingRepository bookingRepository;

    /**
     * A dispute is visible to the company that raised it and to the other
     * company on the underlying booking (shipper/transporter), since a
     * dispute can be raised against either party.
     */
    private boolean isParticipant(Integer companyId, Dispute dispute) {
        if (companyId == null || dispute == null) return false;
        if (companyId.equals(dispute.getRaisedByCompanyId())) return true;
        if (dispute.getBookingId() == null) return false;
        MarketplaceBooking booking = bookingRepository.findById(dispute.getBookingId()).orElse(null);
        return booking != null
                && (companyId.equals(booking.getShipperCompanyId()) || companyId.equals(booking.getTransporterCompanyId()));
    }

    @Transactional
    public GenericDataDTO raiseDispute(LoggedInUser user, Long bookingId, DisputeRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Dispute dispute = disputeMapper.toEntity(request);
            dispute.setBookingId(bookingId);
            dispute.setRaisedByStaffId(user.getStaffId());
            dispute.setRaisedByCompanyId(user.getCompanyId());
            dispute.setStatus(com.cargosetu.marketplace.enums.DisputeStatus.OPEN);
            Dispute saved = disputeRepository.save(dispute);

            response.setData(disputeMapper.toResponse(saved));
            response.setResponseCode(CommonStatusCode.CREATED);
        } catch (Exception e) {
            log.error("Error raising dispute", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getDispute(LoggedInUser user, Long disputeId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Dispute dispute = disputeRepository.findById(disputeId).orElse(null);
            if (dispute == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), dispute)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to view this dispute");
                return response;
            }
            response.setData(disputeMapper.toResponse(dispute));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error getting dispute", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getMyDisputes(LoggedInUser user) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.UNAUTHORIZED);
                return response;
            }
            java.util.List<Dispute> disputes = disputeRepository.findAll().stream()
                    .filter(d -> isParticipant(user.getCompanyId(), d))
                    .toList();
            response.setDataList(disputeMapper.toResponseList(disputes));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error listing disputes", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    @Transactional
    public GenericDataDTO updateDispute(LoggedInUser user, Long disputeId, DisputeUpdateRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Dispute dispute = disputeRepository.findById(disputeId).orElse(null);
            if (dispute == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                return response;
            }
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), dispute)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to update this dispute");
                return response;
            }
            if (request != null) {
                if (request.getStatus() != null) dispute.setStatus(request.getStatus());
                if (request.getResolution() != null) dispute.setResolution(request.getResolution());
                if (request.getPriority() != null) dispute.setPriority(request.getPriority());
                if (request.getStatus() == com.cargosetu.marketplace.enums.DisputeStatus.RESOLVED) {
                    dispute.setResolvedByStaffId(user.getStaffId());
                    dispute.setResolvedAt(java.time.LocalDateTime.now());
                }
            }
            Dispute saved = disputeRepository.save(dispute);
            response.setData(disputeMapper.toResponse(saved));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error updating dispute", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    @Transactional
    public GenericDataDTO addEvidence(LoggedInUser user, Long disputeId, String evidenceType, String fileRef, String description) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            Dispute dispute = disputeRepository.findById(disputeId).orElseThrow();
            if (user != null && user.getCompanyId() != null && !isParticipant(user.getCompanyId(), dispute)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized to add evidence to this dispute");
                return response;
            }
            DisputeEvidence evidence = new DisputeEvidence();
            evidence.setDisputeId(dispute.getId());
            evidence.setEvidenceType(evidenceType);
            evidence.setFileRef(fileRef);
            evidence.setDescription(description);
            evidenceRepository.save(evidence);
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error adding dispute evidence", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }
}
