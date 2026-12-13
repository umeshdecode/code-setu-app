package com.cargosetu.movedocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.model.Company;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.utils.OptionLists;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

import static com.cargosetu.movedocs.MoveDocSupport.trim;

/**
 * Customer survey links (Phase G4c). Staff send the customer a link; the customer lists their goods
 * room by room on a public page (no login), and submitting adds them to the move's packing list.
 */
@Service
public class SurveyLinkService {

    static final int DEFAULT_DAYS = 7;
    static final int MAX_DAYS = 30;
    static final int MAX_ITEMS = 300;
    /** Links one move may have open at once. */
    static final int MAX_OPEN = 5;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();

    private final SurveyLinkRepository repository;
    private final ShiftingRepository shiftings;
    private final ShiftInventoryItemRepository inventory;
    private final CompanyRepository companies;
    private final MoveDocSupport support;
    private final OptionListService options;
    private final I18nService i18n;

    /** Public address of the backend, e.g. https://api.example.in. Blank: taken from the request. */
    @Value("${app.public-base-url:}")
    private String publicBaseUrl;

    public SurveyLinkService(SurveyLinkRepository repository, ShiftingRepository shiftings, ShiftInventoryItemRepository inventory,
                             CompanyRepository companies, MoveDocSupport support, OptionListService options, I18nService i18n) {
        this.repository = repository;
        this.shiftings = shiftings;
        this.inventory = inventory;
        this.companies = companies;
        this.support = support;
        this.options = options;
        this.i18n = i18n;
    }

    // ── Staff ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<SurveyLinkData.Link> forShifting(LoggedInUser user, Long shiftingId) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        LocalDateTime now = LocalDateTime.now();
        return repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(), s.getShiftingId()).stream()
                .map(l -> toData(l, now)).toList();
    }

    @Transactional
    public SurveyLinkData.Link create(LoggedInUser user, Long shiftingId, SurveyLinkData.CreateRequest req) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        int days = req == null || req.getValidDays() == null ? DEFAULT_DAYS : req.getValidDays();
        if (days < 1 || days > MAX_DAYS) throw new IllegalArgumentException("A survey link can stay open 1 to " + MAX_DAYS + " days.");
        LocalDateTime now = LocalDateTime.now();
        long open = repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(), s.getShiftingId()).stream()
                .filter(l -> "ACTIVE".equals(l.state(now))).count();
        if (open >= MAX_OPEN) throw new IllegalArgumentException("This move already has " + MAX_OPEN + " open survey links. Stop one first.");
        SurveyLink l = new SurveyLink();
        l.setCompanyId(s.getCompanyId());
        l.setShiftingId(s.getShiftingId());
        l.setToken(newToken());
        l.setExpiresAt(now.plusDays(days));
        l.setCreatedBy(user.getStaffId());
        l.setCreatedAt(now);
        repository.save(l);
        return toData(l, now);
    }

    @Transactional
    public SurveyLinkData.Link revoke(LoggedInUser user, String token) {
        SurveyLink l = repository.findByToken(token)
                .filter(x -> Objects.equals(x.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Survey link not found"));
        LocalDateTime now = LocalDateTime.now();
        if (!"ACTIVE".equals(l.state(now))) throw new IllegalArgumentException("This link is no longer open.");
        l.setRevokedAt(now);
        repository.save(l);
        return toData(l, now);
    }

    // ── Customer (public, no login) ─────────────────────────────────

    /** What the customer's form shows. Unknown tokens are reported as not found. */
    @Transactional(readOnly = true)
    public SurveyLinkData.Form form(String token, String lang) {
        SurveyLink l = byToken(token);
        Shifting s = shiftings.findById(l.getShiftingId()).orElseThrow(() -> new NoSuchElementException("Survey link not found"));
        Company c = companies.findById(l.getCompanyId()).orElse(null);
        SurveyLinkData.Form f = new SurveyLinkData.Form();
        f.setState(l.state(LocalDateTime.now()));
        if (c != null) {
            f.setCompanyName(StringUtils.hasText(c.getTradeName()) ? c.getTradeName() : c.getCompanyName());
            f.setCompanyPhone(c.getContactNo1() == null ? null : String.valueOf(c.getContactNo1()));
        }
        String name = MoveDocSupport.customerName(s);
        f.setCustomerName(name == null ? null : name.split("\\s+")[0]);
        f.setFromCity(s.getShiftFromCity());
        f.setToCity(s.getShiftToCity());
        f.setExpiresAt(l.getExpiresAt());
        for (OptionItem o : options.list(OptionLists.SURVEY_ROOM)) f.getRooms().add(choice(o, lang));
        for (OptionItem o : options.list(OptionLists.ITEM_VOLUME)) f.getItems().add(choice(o, lang));
        return f;
    }

    /** Adds the customer's items to the move's packing list. A link takes one submission. */
    @Transactional
    public int submit(String token, SurveyLinkData.Submission sub) {
        SurveyLink l = byToken(token);
        LocalDateTime now = LocalDateTime.now();
        switch (l.state(now)) {
            case "SUBMITTED" -> throw new IllegalArgumentException("This list was already sent. Thank you!");
            case "EXPIRED", "REVOKED" -> throw new IllegalArgumentException("This link has expired. Please ask the company for a new one.");
            default -> {
            }
        }
        if (sub == null || sub.getItems() == null || sub.getItems().isEmpty()) throw new IllegalArgumentException("Add at least one item.");
        if (sub.getItems().size() > MAX_ITEMS) throw new IllegalArgumentException("Add at most " + MAX_ITEMS + " items.");
        Shifting s = shiftings.findById(l.getShiftingId()).orElseThrow(() -> new NoSuchElementException("Survey link not found"));
        String condition = options.defaultCode(OptionLists.PACKING_CONDITION);
        List<ShiftInventoryItem> rows = new ArrayList<>();
        for (SurveyLinkData.Item i : sub.getItems()) {
            if (i == null) continue;
            String type = StringUtils.hasText(i.getItemType()) && options.isValid(OptionLists.ITEM_VOLUME, i.getItemType().trim())
                    ? i.getItemType().trim() : null;
            String name = trim(i.getItemName(), 200, "Item name");
            if (name == null && type != null) name = options.labelOf(OptionLists.ITEM_VOLUME, type);
            if (name == null) continue;
            int qty = i.getQuantity() == null ? 1 : i.getQuantity();
            if (qty < 1 || qty > 500) throw new IllegalArgumentException("Check the quantity of " + name + ".");
            BigDecimal value = i.getDeclaredValue();
            if (value != null && (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100_000_000)) > 0)) {
                throw new IllegalArgumentException("Check the value of " + name + ".");
            }
            String room = trim(i.getRoom(), 100, "Room");
            if (room != null && options.isValid(OptionLists.SURVEY_ROOM, room)) room = options.labelOf(OptionLists.SURVEY_ROOM, room);
            ShiftInventoryItem e = new ShiftInventoryItem();
            e.setShifting(s);
            e.setStaffId(l.getCreatedBy());
            e.setRoomName(room == null ? options.labelOf(OptionLists.SURVEY_ROOM, "OTHER") : room);
            e.setItemName(name);
            e.setItemType(type);
            e.setQuantity(qty);
            e.setDeclaredValue(value == null ? null : value.doubleValue());
            e.setRemarks(trim(i.getRemarks(), 250, "Remarks"));
            e.setConditionStatus(condition == null ? "GOOD" : condition);
            e.setPacked(false);
            e.setLoaded(false);
            e.setUnloaded(false);
            rows.add(e);
        }
        if (rows.isEmpty()) throw new IllegalArgumentException("Add at least one item.");
        inventory.saveAll(rows);
        l.setSubmittedAt(now);
        l.setItemCount(rows.size());
        l.setCustomerNote(trim(sub.getNote(), 1000, "Note"));
        repository.save(l);
        return rows.size();
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private SurveyLink byToken(String token) {
        if (!StringUtils.hasText(token) || token.length() > 64) throw new NoSuchElementException("Survey link not found");
        return repository.findByToken(token).orElseThrow(() -> new NoSuchElementException("Survey link not found"));
    }

    private SurveyLinkData.Choice choice(OptionItem o, String lang) {
        SurveyLinkData.Choice c = new SurveyLinkData.Choice();
        c.setCode(o.getCode());
        c.setLabel(i18n.optionLabel(o, lang));
        return c;
    }

    static String newToken() {
        StringBuilder b = new StringBuilder(24);
        for (int i = 0; i < 24; i++) b.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        return b.toString();
    }

    public String url(String token) {
        String base = publicBaseUrl;
        if (!StringUtils.hasText(base) && RequestContextHolder.getRequestAttributes() != null) {
            base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        }
        return (base == null ? "" : base.replaceAll("/+$", "")) + "/public/survey/" + token;
    }

    SurveyLinkData.Link toData(SurveyLink l, LocalDateTime now) {
        SurveyLinkData.Link d = new SurveyLinkData.Link();
        d.setToken(l.getToken());
        d.setUrl(url(l.getToken()));
        d.setState(l.state(now));
        d.setExpiresAt(l.getExpiresAt());
        d.setSubmittedAt(l.getSubmittedAt());
        d.setItemCount(l.getItemCount());
        d.setCustomerNote(l.getCustomerNote());
        d.setCreatedAt(l.getCreatedAt());
        return d;
    }
}
