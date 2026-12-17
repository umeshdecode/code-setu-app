package com.cargosetu.attendance;

import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

/**
 * Attendance (HR phase S2). Every staff member punches and sees their own days; seeing others,
 * marking, approving and settings are checked per record with permission scopes in the services.
 */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/attendance")
@PreAuthorize("isAuthenticated()")
public class AttendanceController {

    private final AttendanceService attendance;
    private final AttendanceRequestService requests;
    private final AttendanceSetupService setup;

    public AttendanceController(AttendanceService attendance, AttendanceRequestService requests, AttendanceSetupService setup) {
        this.attendance = attendance;
        this.requests = requests;
        this.setup = setup;
    }

    static GenericDataDTO ok(Object data, String message) {
        GenericDataDTO dto = new GenericDataDTO();
        dto.setResponseCode(CommonStatusCode.SUCCESS);
        dto.setResponseMessege(message);
        dto.setData(data);
        return dto;
    }

    /** Punch in / out (multipart: type, latitude, longitude, ... and an optional selfie photo). */
    @PostMapping("/punch")
    public GenericDataDTO punch(@RequestParam String type,
                                @RequestParam(required = false) Double latitude,
                                @RequestParam(required = false) Double longitude,
                                @RequestParam(required = false) Double accuracy,
                                @RequestParam(required = false) String address,
                                @RequestParam(required = false) String deviceTime,
                                @RequestParam(required = false) Boolean offline,
                                @RequestParam(required = false) Boolean mocked,
                                @RequestParam(required = false) String clientId,
                                @RequestParam(required = false) String note,
                                @RequestParam(required = false) MultipartFile selfie) {
        var data = attendance.punch(new AttendanceService.PunchRequest(type, latitude, longitude, accuracy, address,
                deviceTime, offline, mocked, clientId, note), selfie);
        if ("IN".equalsIgnoreCase(type)) return ok(data, "Punched in");
        return ok(data, "Punched out");
    }

    @GetMapping("/me/today")
    public GenericDataDTO today() {
        return ok(attendance.today(), "Success");
    }

    /** A month calendar: ?month=2026-12 and, for someone else, ?staffId=. */
    @GetMapping("/month")
    public GenericDataDTO month(@RequestParam(required = false) Long staffId, @RequestParam(required = false) String month) {
        return ok(attendance.month(staffId, month), "Success");
    }

    @GetMapping("/day")
    public GenericDataDTO day(@RequestParam(required = false) Long staffId,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(attendance.day(staffId, date), "Success");
    }

    @GetMapping("/punches/{punchId}/selfie")
    public ResponseEntity<byte[]> selfie(@PathVariable Long punchId) {
        byte[] bytes = attendance.selfie(punchId);
        if (bytes == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "image/jpeg")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(bytes);
    }

    @GetMapping("/today-board")
    public GenericDataDTO board(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(attendance.board(date), "Success");
    }

    @PostMapping("/mark")
    public GenericDataDTO mark(@RequestBody AttendanceService.MarkRequest body) {
        return ok(attendance.mark(body), "Attendance marked");
    }

    // ── Corrections ──

    @PostMapping("/requests")
    public GenericDataDTO createRequest(@RequestBody AttendanceRequestService.CreateRequest body) {
        return ok(requests.create(body), "Correction sent for approval");
    }

    /** ?mine=true for the user's own; otherwise the team's requests they may decide. ?status=PENDING */
    @GetMapping("/requests")
    public GenericDataDTO listRequests(@RequestParam(defaultValue = "true") boolean mine,
                                       @RequestParam(required = false) String status) {
        return ok(requests.list(mine, status), "Success");
    }

    @PostMapping("/requests/{requestId}/approve")
    public GenericDataDTO approve(@PathVariable Long requestId,
                                  @RequestBody(required = false) AttendanceRequestService.Decision body) {
        return ok(requests.approve(requestId, body), "Correction approved");
    }

    @PostMapping("/requests/{requestId}/reject")
    public GenericDataDTO reject(@PathVariable Long requestId,
                                 @RequestBody(required = false) AttendanceRequestService.Decision body) {
        return ok(requests.reject(requestId, body), "Correction rejected");
    }

    @PostMapping("/requests/{requestId}/cancel")
    public GenericDataDTO cancel(@PathVariable Long requestId) {
        return ok(requests.cancel(requestId), "Request cancelled");
    }

    // ── Settings, shifts, sites ──

    @GetMapping("/settings")
    public GenericDataDTO settings() {
        return ok(setup.setup(), "Success");
    }

    @PutMapping("/settings")
    public GenericDataDTO saveSettings(@RequestBody AttendanceSetupService.SettingsRequest body) {
        return ok(setup.saveSettings(body), "Attendance settings saved");
    }

    @PostMapping("/shifts")
    public GenericDataDTO addShift(@RequestBody AttendanceSetupService.ShiftRequest body) {
        return ok(setup.saveShift(null, body), "Shift saved");
    }

    @PutMapping("/shifts/{shiftId}")
    public GenericDataDTO updateShift(@PathVariable Long shiftId, @RequestBody AttendanceSetupService.ShiftRequest body) {
        return ok(setup.saveShift(shiftId, body), "Shift saved");
    }

    @DeleteMapping("/shifts/{shiftId}")
    public GenericDataDTO deleteShift(@PathVariable Long shiftId) {
        return ok(setup.deleteShift(shiftId), "Shift removed");
    }

    @PostMapping("/sites")
    public GenericDataDTO addSite(@RequestBody AttendanceSetupService.SiteRequest body) {
        return ok(setup.saveSite(null, body), "Work site saved");
    }

    @PutMapping("/sites/{siteId}")
    public GenericDataDTO updateSite(@PathVariable Long siteId, @RequestBody AttendanceSetupService.SiteRequest body) {
        return ok(setup.saveSite(siteId, body), "Work site saved");
    }

    @DeleteMapping("/sites/{siteId}")
    public GenericDataDTO deleteSite(@PathVariable Long siteId) {
        return ok(setup.deleteSite(siteId), "Work site removed");
    }
}
