package com.cargosetu.i18n;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.OptionLists;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The language a user runs the apps in (APP_LANGUAGE: EN, HI). Saved on the user so it follows
 * them to every phone and the web. The apps then send it as Accept-Language on each call.
 */
@RestController
@RequestMapping("/api/v2/cargosetu/profile/language")
@RequiredArgsConstructor
public class ProfileLanguageController {

    private final StaffRepository staffRepository;
    private final CustomerRepository customerRepository;
    private final OptionListService options;

    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ResponseEntity<GenericDataDTO> get(@AuthenticationPrincipal LoggedInUser user) {
        return ResponseEntity.ok(ok("Language fetched", view(current(user))));
    }

    @PreAuthorize("isAuthenticated()")
    @PutMapping
    @Transactional
    public ResponseEntity<GenericDataDTO> update(@AuthenticationPrincipal LoggedInUser user,
                                                 @RequestBody Map<String, String> body) {
        String code = body == null || body.get("language") == null ? null : body.get("language").trim().toUpperCase();
        if (code == null || !options.isValid(OptionLists.APP_LANGUAGE, code)) {
            GenericDataDTO bad = new GenericDataDTO();
            bad.setResponseCode(400);
            bad.setResponseMessege("Unknown language");
            return ResponseEntity.badRequest().body(bad);
        }
        if (isCustomer(user)) {
            customerRepository.findById(user.getStaffId()).ifPresent(c -> {
                c.setPreferredLanguage(code);
                customerRepository.save(c);
            });
        } else {
            staffRepository.findById(user.getStaffId()).ifPresent(s -> {
                s.setPreferredLanguage(code);
                staffRepository.save(s);
            });
        }
        return ResponseEntity.ok(ok("Language updated", view(code)));
    }

    private String current(LoggedInUser user) {
        if (user == null || user.getStaffId() == null) return null;
        if (isCustomer(user)) {
            return customerRepository.findById(user.getStaffId()).map(c -> c.getPreferredLanguage()).orElse(null);
        }
        return staffRepository.findById(user.getStaffId()).map(s -> s.getPreferredLanguage()).orElse(null);
    }

    private static boolean isCustomer(LoggedInUser user) {
        return user.getRoles() != null && user.getRoles().contains("CUSTOMER");
    }

    private Map<String, Object> view(String code) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("language", code);
        OptionItem o = code == null ? null : options.find(OptionLists.APP_LANGUAGE, code).orElse(null);
        m.put("locale", o == null ? null : OptionListService.parseMeta(o).path("locale").asText(null));
        return m;
    }

    private static GenericDataDTO ok(String message, Object data) {
        GenericDataDTO r = new GenericDataDTO();
        r.setResponseCode(CommonStatusCode.SUCCESS);
        r.setResponseMessege(message);
        r.setData(data);
        return r;
    }
}
