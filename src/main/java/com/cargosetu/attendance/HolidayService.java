package com.cargosetu.attendance;

import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.OptionItem;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static com.cargosetu.attendance.AttendanceSetupService.invalid;
import static com.cargosetu.attendance.AttendanceSetupService.notFound;

/** The company's yearly holiday calendar. Everyone reads it; HOLIDAY_MANAGE changes it. */
@Service
public class HolidayService {

    public static final String PERM_MANAGE = "HOLIDAY_MANAGE";
    public static final String HOLIDAY_TYPE = "HOLIDAY_TYPE";

    private final HolidayRepository holidays;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public HolidayService(HolidayRepository holidays, AccessScopeService access, OptionListService options, I18nService i18n) {
        this.holidays = holidays;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    private Integer myCompany() {
        Integer companyId = access.me().companyId();
        if (companyId == null) throw invalid("Set up your company first");
        return companyId;
    }

    private void requireManage() {
        if (!access.holds(PERM_MANAGE)) throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
    }

    /** Holidays between two dates (all branches), for the attendance calendar. */
    public List<Holiday> between(Integer companyId, LocalDate from, LocalDate to) {
        return holidays.findByCompanyIdAndIsDeletedFalseAndHolidayDateBetweenOrderByHolidayDateAsc(companyId, from, to);
    }

    /** True when the holiday type gives a paid day off to everyone (optional holidays do not). */
    public boolean counts(Holiday h) {
        return options.meta(HOLIDAY_TYPE, h.getHolidayType()).path("counts").asBoolean(true);
    }

    /** Holiday name in the reader's language: national holidays have a Hindi name in the option list. */
    public String nameOf(Holiday h, String lang) {
        if ("NATIONAL".equals(h.getHolidayType())) {
            for (OptionItem o : options.list(AttendanceSetupService.NATIONAL_HOLIDAY)) {
                if (o.getLabel().equalsIgnoreCase(h.getName())) return i18n.optionLabel(o, lang);
            }
        }
        return h.getName();
    }

    public Map<String, Object> view(Holiday h, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("holidayId", h.getHolidayId());
        m.put("date", h.getHolidayDate());
        m.put("name", nameOf(h, lang));
        m.put("type", h.getHolidayType());
        m.put("typeLabel", options.find(HOLIDAY_TYPE, h.getHolidayType()).map(o -> i18n.optionLabel(o, lang)).orElse(h.getHolidayType()));
        m.put("color", options.meta(HOLIDAY_TYPE, h.getHolidayType()).path("color").asText(null));
        m.put("counts", counts(h));
        m.put("branchIds", AttendanceRules.ids(h.getBranchIds()));
        m.put("weekday", h.getHolidayDate().getDayOfWeek().getValue());
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(Integer year) {
        Integer companyId = myCompany();
        int y = year == null ? AttendanceRules.today().getYear() : year;
        String lang = Lang.current();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Holiday h : between(companyId, LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31))) rows.add(view(h, lang));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("year", y);
        m.put("holidays", rows);
        m.put("canEdit", access.holds(PERM_MANAGE));
        return m;
    }

    public record HolidayRequest(LocalDate date, String name, String type, List<Long> branchIds) {}

    @Transactional
    public Map<String, Object> save(Long holidayId, HolidayRequest r) {
        requireManage();
        Integer companyId = myCompany();
        Holiday h;
        if (holidayId == null) {
            h = new Holiday();
            h.setCompanyId(companyId);
            h.setCreatedBy(access.me().staffId());
            h.setCreatedAt(LocalDateTime.now());
        } else {
            h = holidays.findById(holidayId).filter(x -> companyId.equals(x.getCompanyId()) && !Boolean.TRUE.equals(x.getIsDeleted()))
                    .orElseThrow(() -> notFound("Holiday not found"));
        }
        if (r.date() == null) throw invalid("Choose the holiday date");
        if (r.name() == null || r.name().isBlank()) throw invalid("Enter the holiday name");
        String type = r.type() == null || r.type().isBlank() ? options.defaultCode(HOLIDAY_TYPE) : r.type().trim().toUpperCase();
        if (!options.isValid(HOLIDAY_TYPE, type)) throw invalid("Choose a holiday type from the list");
        for (Holiday other : between(companyId, r.date(), r.date())) {
            if (!Objects.equals(other.getHolidayId(), h.getHolidayId()) && other.getName().equalsIgnoreCase(r.name().trim())) {
                throw invalid("This holiday is already on the calendar");
            }
        }
        h.setHolidayDate(r.date());
        h.setName(r.name().trim());
        h.setHolidayType(type);
        h.setBranchIds(r.branchIds() == null || r.branchIds().isEmpty() ? null
                : String.join(",", r.branchIds().stream().filter(Objects::nonNull).map(String::valueOf).distinct().toList()));
        h.setUpdatedAt(LocalDateTime.now());
        return view(holidays.save(h), Lang.current());
    }

    @Transactional
    public void delete(Long holidayId) {
        requireManage();
        Integer companyId = myCompany();
        Holiday h = holidays.findById(holidayId).filter(x -> companyId.equals(x.getCompanyId()) && !Boolean.TRUE.equals(x.getIsDeleted()))
                .orElseThrow(() -> notFound("Holiday not found"));
        h.setIsDeleted(true);
        h.setUpdatedAt(LocalDateTime.now());
        holidays.save(h);
    }

    /**
     * Copies a year's holidays to another year on the same day and month, skipping ones already
     * there and 29 February. Festival dates move every year, so the copy is a starting point to check.
     */
    @Transactional
    public Map<String, Object> copy(int fromYear, int toYear) {
        requireManage();
        if (fromYear == toYear) throw invalid("Choose a different year to copy to");
        if (toYear < 2000 || toYear > 2100 || fromYear < 2000 || fromYear > 2100) throw invalid("Choose a valid year");
        Integer companyId = myCompany();
        List<Holiday> target = new ArrayList<>(between(companyId, LocalDate.of(toYear, 1, 1), LocalDate.of(toYear, 12, 31)));
        int added = 0;
        for (Holiday h : between(companyId, LocalDate.of(fromYear, 1, 1), LocalDate.of(fromYear, 12, 31))) {
            if (h.getHolidayDate().getMonthValue() == 2 && h.getHolidayDate().getDayOfMonth() == 29) continue;
            LocalDate date = h.getHolidayDate().withYear(toYear);
            boolean exists = target.stream().anyMatch(t -> t.getName().equalsIgnoreCase(h.getName())
                    || t.getHolidayDate().equals(date) && t.getHolidayType().equals(h.getHolidayType()));
            if (exists) continue;
            Holiday c = new Holiday();
            c.setCompanyId(companyId);
            c.setHolidayDate(date);
            c.setName(h.getName());
            c.setHolidayType(h.getHolidayType());
            c.setBranchIds(h.getBranchIds());
            c.setCreatedBy(access.me().staffId());
            c.setCreatedAt(LocalDateTime.now());
            c.setUpdatedAt(LocalDateTime.now());
            holidays.save(c);
            target.add(c);
            added++;
        }
        Map<String, Object> m = list(toYear);
        m.put("added", added);
        return m;
    }
}
