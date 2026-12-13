package com.cargosetu.service;

import com.cargosetu.dto.CompanyBadgeDTO;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.CompanyBadge;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.CompanyBadgeRepository;
import com.cargosetu.utils.OptionLists;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.*;

/** Certification badges (COMPANY_BADGE) a company prints in its document header. */
@Service
public class CompanyBadgeService {

    public static final int MAX_BADGES = 6;

    private final CompanyBadgeRepository repository;
    private final OptionListService options;
    private final I18nService i18n;

    public CompanyBadgeService(CompanyBadgeRepository repository, OptionListService options, I18nService i18n) {
        this.repository = repository;
        this.options = options;
        this.i18n = i18n;
    }

    /** Error text for a bad list, or null. */
    public String validate(List<CompanyBadgeDTO> badges) {
        if (badges == null) return null;
        if (badges.size() > MAX_BADGES) return "Add at most " + MAX_BADGES + " badges.";
        Set<String> seen = new HashSet<>();
        for (CompanyBadgeDTO b : badges) {
            String code = b.getBadgeCode() == null ? null : b.getBadgeCode().trim().toUpperCase(Locale.ROOT);
            if (!options.isValid(OptionLists.COMPANY_BADGE, code)) return "Unknown badge: " + b.getBadgeCode();
            if (!seen.add(code)) return "Badge " + code + " is added twice.";
            if (b.getCertificateNo() != null && b.getCertificateNo().length() > 100) return "Certificate number is too long.";
        }
        return null;
    }

    /** Replaces the company's badges; null leaves them as they are. */
    @Transactional
    public void replace(Integer companyId, List<CompanyBadgeDTO> badges) {
        if (badges == null || companyId == null) return;
        repository.deleteByCompanyId(companyId);
        repository.flush();
        int order = 0;
        for (CompanyBadgeDTO b : badges) {
            CompanyBadge e = new CompanyBadge();
            e.setCompanyId(companyId);
            e.setBadgeCode(b.getBadgeCode().trim().toUpperCase(Locale.ROOT));
            e.setCertificateNo(StringUtils.hasText(b.getCertificateNo()) ? b.getCertificateNo().trim() : null);
            e.setValidTill(b.getValidTill());
            e.setSortOrder(++order);
            repository.save(e);
        }
    }

    /** Badges for the apps, labels in the caller's language. */
    public List<CompanyBadgeDTO> view(Integer companyId) {
        if (companyId == null) return List.of();
        String lang = Lang.current();
        List<CompanyBadgeDTO> out = new ArrayList<>();
        for (CompanyBadge b : repository.findByCompanyIdOrderBySortOrderAscIdAsc(companyId)) {
            String label = options.find(OptionLists.COMPANY_BADGE, b.getBadgeCode())
                    .map(o -> i18n.optionLabel(o, lang)).orElse(b.getBadgeCode());
            out.add(new CompanyBadgeDTO(b.getBadgeCode(), b.getCertificateNo(), b.getValidTill(), label));
        }
        return out;
    }

    /**
     * Badges for a PDF header: {label, short, color, certificateNo, image}. Expired badges are left
     * out. Labels stay in English; the document localizer translates them.
     */
    public List<Map<String, Object>> forDocument(Integer companyId) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (companyId == null) return out;
        LocalDate today = LocalDate.now();
        for (CompanyBadge b : repository.findByCompanyIdOrderBySortOrderAscIdAsc(companyId)) {
            if (b.getValidTill() != null && b.getValidTill().isBefore(today)) continue;
            Optional<OptionItem> o = options.find(OptionLists.COMPANY_BADGE, b.getBadgeCode());
            if (o.isEmpty()) continue;
            var meta = OptionListService.parseMeta(o.get());
            Map<String, Object> m = new HashMap<>();
            m.put("label", o.get().getLabel());
            m.put("short", meta.path("short").asText(o.get().getCode()));
            m.put("color", meta.path("color").asText("#1f4e79"));
            String image = meta.path("image").asText(null);
            m.put("image", image != null && image.startsWith("data:image/") ? image : null);
            m.put("certificateNo", b.getCertificateNo());
            out.add(m);
        }
        return out;
    }
}
