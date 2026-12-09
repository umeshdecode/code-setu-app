package com.cargosetu.quotation.service;

import com.cargosetu.model.Company;
import com.cargosetu.model.OptionItem;
import com.cargosetu.quotation.entity.CompanyChargeHead;
import com.cargosetu.quotation.repository.CompanyChargeHeadRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Each company's charge heads (transport, packing, freight...). The heads come from the
 * CHARGE_HEAD option list; a company keeps its own GST rate, SAC and default rate per head
 * so a rate can change without a release.
 */
@Service
public class ChargeHeadService {

    private final OptionListService options;
    private final CompanyChargeHeadRepository repository;

    public ChargeHeadService(OptionListService options, CompanyChargeHeadRepository repository) {
        this.options = options;
        this.repository = repository;
    }

    /** A charge head as the apps see it: the company's settings plus the option's rules. */
    public record ChargeHeadView(String code, String label, String sacCode, BigDecimal gstRate, String rateBasis,
                                 BigDecimal defaultRate, Integer sortOrder, Boolean isActive, List<String> types,
                                 boolean optional, boolean gta, boolean percentOfDeclared) {
    }

    /** Settings sent by the app to change a head. Null fields keep their value. */
    public record ChargeHeadUpdate(String code, String label, String sacCode, BigDecimal gstRate, String rateBasis,
                                   BigDecimal defaultRate, Integer sortOrder, Boolean isActive) {
    }

    /**
     * The company's charge heads: its saved rows, plus an unsaved default row for any CHARGE_HEAD
     * option it has no row for yet. Read only, so many requests can read at once without locking:
     * rows are written only when the company changes its heads (see {@link #seedMissing}).
     */
    public List<CompanyChargeHead> heads(Company company) {
        Map<String, CompanyChargeHead> existing = new LinkedHashMap<>();
        for (CompanyChargeHead h : repository.findByCompanyIdOrderBySortOrderAsc(company.getCompanyId())) {
            existing.put(h.getChargeCode(), h);
        }
        BigDecimal gtaRate = gtaRate(company);
        for (OptionItem o : options.list(OptionLists.CHARGE_HEAD)) {
            if (!existing.containsKey(o.getCode())) existing.put(o.getCode(), defaults(company.getCompanyId(), o, gtaRate));
        }
        List<CompanyChargeHead> all = new ArrayList<>(existing.values());
        all.sort(Comparator.comparing(h -> h.getSortOrder() == null ? 0 : h.getSortOrder()));
        return all;
    }

    /**
     * Saves a row for every head the company does not have yet. Uses INSERT IGNORE on the
     * (company_id, charge_code) unique key, so two requests seeding the same company at once
     * skip each other's rows instead of failing.
     */
    @Transactional
    public void seedMissing(Company company) {
        for (CompanyChargeHead h : heads(company)) {
            if (h.getId() != null) continue;
            repository.insertIgnore(h.getCompanyId(), h.getChargeCode(), h.getLabel(), h.getSacCode(), h.getGstRate(),
                    h.getRateBasis(), h.getDefaultRate(), h.getSortOrder(), h.getIsActive(), LocalDateTime.now());
        }
    }

    /** A new row for one CHARGE_HEAD option, with defaults from its meta. */
    private CompanyChargeHead defaults(Integer companyId, OptionItem o, BigDecimal gtaRate) {
        JsonNode meta = OptionListService.parseMeta(o);
        CompanyChargeHead h = new CompanyChargeHead();
        h.setCompanyId(companyId);
        h.setChargeCode(o.getCode());
        h.setSacCode(meta.path("sac").asText(null));
        boolean gta = meta.path("gta").asBoolean(false);
        BigDecimal gst = meta.has("gst") ? new BigDecimal(meta.path("gst").asText()) : null;
        // Freight heads follow the company's GTA tax mode (5% or 18%) when it has one.
        h.setGstRate(gta && gtaRate != null && meta.path("types").toString().contains("FREIGHT") ? gtaRate : gst);
        h.setRateBasis(meta.path("basis").asText(null));
        h.setDefaultRate(meta.has("defaultRate") ? new BigDecimal(meta.path("defaultRate").asText()) : null);
        h.setSortOrder(o.getSortOrder());
        h.setIsActive(true);
        return h;
    }

    @Transactional(readOnly = true)
    public List<ChargeHeadView> list(Company company) {
        List<ChargeHeadView> views = new ArrayList<>();
        for (CompanyChargeHead h : heads(company)) {
            Optional<OptionItem> option = options.find(OptionLists.CHARGE_HEAD, h.getChargeCode());
            if (option.isEmpty()) continue; // option was deactivated
            views.add(view(h, option.get()));
        }
        return views;
    }

    @Transactional
    public List<ChargeHeadView> update(Company company, List<ChargeHeadUpdate> updates) {
        seedMissing(company);
        for (ChargeHeadUpdate u : updates) {
            CompanyChargeHead h = repository.findByCompanyIdAndChargeCode(company.getCompanyId(), u.code())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown charge head " + u.code()));
            if (u.gstRate() != null) {
                if (!options.isValid(OptionLists.GST_RATE, u.gstRate().stripTrailingZeros().toPlainString())) {
                    throw new IllegalArgumentException("GST rate " + u.gstRate().toPlainString() + "% is not in the list.");
                }
                h.setGstRate(u.gstRate());
            }
            if (u.rateBasis() != null) {
                if (!options.isValid(OptionLists.RATE_BASIS, u.rateBasis())) {
                    throw new IllegalArgumentException("Unknown rate basis " + u.rateBasis());
                }
                h.setRateBasis(u.rateBasis());
            }
            if (u.sacCode() != null) {
                String sac = u.sacCode().trim();
                if (!sac.isEmpty() && !sac.matches("\\d{4,8}")) {
                    throw new IllegalArgumentException("SAC must be 4 to 8 digits.");
                }
                h.setSacCode(sac.isEmpty() ? null : sac);
            }
            if (u.label() != null) h.setLabel(StringUtils.hasText(u.label()) ? u.label().trim() : null);
            if (u.defaultRate() != null) {
                if (u.defaultRate().signum() < 0) throw new IllegalArgumentException("Default rate can't be negative.");
                h.setDefaultRate(u.defaultRate());
            }
            if (u.sortOrder() != null) h.setSortOrder(u.sortOrder());
            if (u.isActive() != null) h.setIsActive(u.isActive());
            h.setUpdatedAt(LocalDateTime.now());
            repository.save(h);
        }
        return list(company);
    }

    public ChargeHeadView view(CompanyChargeHead h, OptionItem option) {
        JsonNode meta = OptionListService.parseMeta(option);
        List<String> types = new ArrayList<>();
        meta.path("types").forEach(t -> types.add(t.asText()));
        String basis = h.getRateBasis();
        boolean percent = meta.path("percentOfDeclared").asBoolean(false)
                || (basis != null && options.meta(OptionLists.RATE_BASIS, basis).path("percentOfDeclared").asBoolean(false));
        return new ChargeHeadView(h.getChargeCode(),
                StringUtils.hasText(h.getLabel()) ? h.getLabel() : option.getLabel(),
                h.getSacCode(), h.getGstRate(), basis, h.getDefaultRate(), h.getSortOrder(), h.getIsActive(),
                types, meta.path("optional").asBoolean(false), meta.path("gta").asBoolean(false), percent);
    }

    /** GST rate of the company's GTA tax mode (meta ratePercent), or null. */
    private BigDecimal gtaRate(Company company) {
        if (!StringUtils.hasText(company.getGtaTaxMode())) return null;
        JsonNode rate = options.meta(OptionLists.GTA_TAX_MODE, company.getGtaTaxMode()).path("ratePercent");
        return rate.isMissingNode() || rate.isNull() ? null : new BigDecimal(rate.asText());
    }
}
