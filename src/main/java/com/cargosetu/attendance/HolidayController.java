package com.cargosetu.attendance;

import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static com.cargosetu.attendance.AttendanceController.ok;

/** Company holiday calendar. Everyone reads; HOLIDAY_MANAGE adds, changes, removes and copies. */
@RestController
@RequestMapping(BaseURL.BASE_URL + "/holidays")
@PreAuthorize("isAuthenticated()")
public class HolidayController {

    private final HolidayService holidays;

    public HolidayController(HolidayService holidays) {
        this.holidays = holidays;
    }

    public record CopyRequest(Integer fromYear, Integer toYear) {}

    @GetMapping
    public GenericDataDTO list(@RequestParam(required = false) Integer year) {
        return ok(holidays.list(year), "Success");
    }

    @PostMapping
    public GenericDataDTO add(@RequestBody HolidayService.HolidayRequest body) {
        return ok(holidays.save(null, body), "Holiday saved");
    }

    @PutMapping("/{holidayId}")
    public GenericDataDTO update(@PathVariable Long holidayId, @RequestBody HolidayService.HolidayRequest body) {
        return ok(holidays.save(holidayId, body), "Holiday saved");
    }

    @DeleteMapping("/{holidayId}")
    public GenericDataDTO delete(@PathVariable Long holidayId) {
        holidays.delete(holidayId);
        return ok(null, "Holiday removed");
    }

    @PostMapping("/copy")
    public GenericDataDTO copy(@RequestBody CopyRequest body) {
        if (body == null || body.fromYear() == null || body.toYear() == null) {
            throw AttendanceSetupService.invalid("Choose a valid year");
        }
        return ok(holidays.copy(body.fromYear(), body.toYear()), "Holidays copied");
    }
}
