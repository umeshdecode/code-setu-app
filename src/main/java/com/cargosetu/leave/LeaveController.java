package com.cargosetu.leave;

import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

/**
 * Leave and comp off (HR phase S3). Everyone applies and sees their own leave; seeing others,
 * approving and leave settings are checked per record with permission scopes in the services.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/leave")
@PreAuthorize("isAuthenticated()")
public class LeaveController {

    private final LeaveService leave;
    private final LeaveBalanceService balances;
    private final LeaveSetupService setup;
    private final CompOffService compOff;

    public LeaveController(LeaveService leave, LeaveBalanceService balances, LeaveSetupService setup, CompOffService compOff) {
        this.leave = leave;
        this.balances = balances;
        this.setup = setup;
        this.compOff = compOff;
    }

    static GenericDataDTO ok(Object data, String message) {
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(CommonStatusCode.SUCCESS);
        dto.setResponseMessege(message);
        dto.setData(data);
        return dto;
    }

    /** My balances (this year) and my recent requests. */
    @GetMapping("/me")
    public GenericDataDTO me() {
        return ok(leave.me(), "Success");
    }

    /** Balances of a person (self, or with LEAVE_READ) for a year. */
    @GetMapping("/balances")
    public GenericDataDTO balances(@RequestParam(required = false) Long staffId, @RequestParam(required = false) Integer year) {
        return ok(balances.balances(staffId, year), "Success");
    }

    @GetMapping("/balances/{leaveTypeId}/history")
    public GenericDataDTO history(@PathVariable Long leaveTypeId, @RequestParam(required = false) Long staffId,
                                  @RequestParam(required = false) Integer year) {
        return ok(balances.history(staffId, leaveTypeId, year), "Success");
    }

    /** HR adds or removes days by hand. */
    @PostMapping("/balances/adjust")
    public GenericDataDTO adjust(@RequestBody LeaveBalanceService.AdjustRequest body) {
        return ok(balances.adjust(body), "Leave balance changed");
    }

    @PostMapping("/preview")
    public GenericDataDTO preview(@RequestBody LeaveService.LeaveInput body) {
        return ok(leave.preview(body), "Success");
    }

    /** Apply (multipart or form fields, with an optional document photo / PDF). */
    @PostMapping(value = "/requests", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
    public GenericDataDTO apply(@RequestParam Long leaveTypeId,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
                                @RequestParam(required = false) String dayPart,
                                @RequestParam(required = false) String reason,
                                @RequestParam(required = false) Boolean acceptUnpaid,
                                @RequestParam(required = false) MultipartFile document) {
        return ok(leave.apply(new LeaveService.LeaveInput(leaveTypeId, fromDate, toDate, dayPart, reason, acceptUnpaid), document),
                "Leave sent for approval");
    }

    /** Apply without a document (JSON body). */
    @PostMapping(value = "/requests", consumes = MediaType.APPLICATION_JSON_VALUE)
    public GenericDataDTO applyJson(@RequestBody LeaveService.LeaveInput body) {
        return ok(leave.apply(body, null), "Leave sent for approval");
    }

    /** ?mine=true for the user's own; otherwise the requests they may decide. ?status=OPEN|PENDING|... */
    @GetMapping("/requests")
    public GenericDataDTO list(@RequestParam(defaultValue = "true") boolean mine, @RequestParam(required = false) String status) {
        return ok(leave.list(mine, status), "Success");
    }

    @GetMapping("/requests/{requestId}")
    public GenericDataDTO get(@PathVariable Long requestId) {
        return ok(leave.get(requestId), "Success");
    }

    @GetMapping("/requests/{requestId}/document")
    public ResponseEntity<byte[]> document(@PathVariable Long requestId) {
        byte[] bytes = leave.document(requestId);
        if (bytes == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        boolean pdf = bytes.length > 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F';
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, pdf ? "application/pdf" : "image/jpeg")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(bytes);
    }

    @PostMapping("/requests/{requestId}/approve")
    public GenericDataDTO approve(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(leave.approve(requestId, body), "Leave approved");
    }

    @PostMapping("/requests/{requestId}/reject")
    public GenericDataDTO reject(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(leave.reject(requestId, body), "Leave rejected");
    }

    @PostMapping("/requests/{requestId}/cancel")
    public GenericDataDTO cancel(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.CancelRequest body) {
        var data = leave.cancel(requestId, body);
        if (LeaveService.CANCEL_REQUESTED.equals(data.get("status"))) return ok(data, "Cancel sent for approval");
        return ok(data, "Leave cancelled");
    }

    @PostMapping("/requests/{requestId}/cancel/approve")
    public GenericDataDTO approveCancel(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(leave.approveCancel(requestId, body), "Leave cancelled");
    }

    @PostMapping("/requests/{requestId}/cancel/reject")
    public GenericDataDTO rejectCancel(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(leave.rejectCancel(requestId, body), "Leave stays approved");
    }

    /** Team leave calendar: ?month=2026-12. */
    @GetMapping("/calendar")
    public GenericDataDTO calendar(@RequestParam(required = false) String month) {
        return ok(leave.calendar(month), "Success");
    }

    // ── Leave types ──

    @GetMapping("/types")
    public GenericDataDTO types() {
        return ok(setup.list(), "Success");
    }

    @PostMapping("/types")
    public GenericDataDTO addType(@RequestBody LeaveSetupService.TypeRequest body) {
        return ok(setup.save(null, body), "Leave type saved");
    }

    @PutMapping("/types/{leaveTypeId}")
    public GenericDataDTO updateType(@PathVariable Long leaveTypeId, @RequestBody LeaveSetupService.TypeRequest body) {
        return ok(setup.save(leaveTypeId, body), "Leave type saved");
    }

    // ── Comp off ──

    /** My comp off: days I can ask for and my requests. */
    @GetMapping("/comp-off/me")
    public GenericDataDTO compOffMine() {
        return ok(compOff.mine(), "Success");
    }

    @PostMapping("/comp-off")
    public GenericDataDTO compOffCreate(@RequestBody CompOffService.CreateRequest body) {
        return ok(compOff.create(body), "Comp off sent for approval");
    }

    /** Requests the user may decide. ?status=OPEN|PENDING|... */
    @GetMapping("/comp-off")
    public GenericDataDTO compOffList(@RequestParam(required = false) String status) {
        return ok(compOff.list(status), "Success");
    }

    @PostMapping("/comp-off/{requestId}/approve")
    public GenericDataDTO compOffApprove(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(compOff.approve(requestId, body), "Comp off approved");
    }

    @PostMapping("/comp-off/{requestId}/reject")
    public GenericDataDTO compOffReject(@PathVariable Long requestId, @RequestBody(required = false) LeaveService.Decision body) {
        return ok(compOff.reject(requestId, body), "Comp off rejected");
    }

    @PostMapping("/comp-off/{requestId}/cancel")
    public GenericDataDTO compOffCancel(@PathVariable Long requestId) {
        return ok(compOff.cancel(requestId), "Request cancelled");
    }
}
