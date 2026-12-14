package com.cargosetu.agreement;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.PhraseBook;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.model.Company;
import com.cargosetu.model.OptionItem;
import com.cargosetu.movedocs.MoveDocSupport;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Service agreements with an electronic signature (Phase G6). Made from a quotation or a move, with
 * the scope and price of the quotation and the company's clauses (AGREEMENT_CLAUSE). The customer
 * signs in person on the staff phone, or on a link (no login) that shows the whole agreement first.
 */
@Service
public class ServiceAgreementService implements DocRefResolver {

    static final String DOC_TYPE = "SERVICE_AGREEMENT";
    static final String METHOD_LINK = "LINK";
    static final String METHOD_IN_PERSON = "IN_PERSON";
    static final int MAX_CLAUSES = 40;
    static final int MAX_SCOPE = 60;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ServiceAgreementRepository repository;
    private final QuotationRepository quotations;
    private final CustomerRepository customers;
    private final CompanyRepository companies;
    private final MoveDocSupport support;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;
    private final I18nService i18n;

    /** Public address of the backend, e.g. https://api.example.in. Blank: taken from the request. */
    @Value("${app.public-base-url:}")
    private String publicBaseUrl;

    public ServiceAgreementService(ServiceAgreementRepository repository, QuotationRepository quotations, CustomerRepository customers,
                                   CompanyRepository companies, MoveDocSupport support, OptionListService options,
                                   DocumentNumberService numbers, DocumentLinkService links, I18nService i18n) {
        this.repository = repository;
        this.quotations = quotations;
        this.customers = customers;
        this.companies = companies;
        this.support = support;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
        this.i18n = i18n;
    }

    @Transactional(readOnly = true)
    public Page<ServiceAgreementData> list(LoggedInUser user, String status, Long shiftingId, String quotationUuid, String q, int page, int size) {
        Integer companyId = user.getCompanyId();
        Long quotationId = StringUtils.hasText(quotationUuid) ? quotation(companyId, quotationUuid).getQuotationId() : null;
        Specification<ServiceAgreement> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(StringUtils.hasText(status) ? root.get("status").in(Arrays.asList(status.split(",")))
                    : cb.notEqual(root.get("status"), ServiceAgreement.CANCELLED));
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (quotationId != null) p.add(cb.equal(root.get("quotationId"), quotationId));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("agreementNo")), like), cb.like(cb.lower(root.get("customerName")), like),
                        cb.like(cb.lower(root.get("customerPhone")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return repository.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "agreementDate", "agreementId"))).map(this::toData);
    }

    /** A new agreement filled from a quotation or a move and the company's clauses, not saved. */
    @Transactional(readOnly = true)
    public ServiceAgreementData draft(LoggedInUser user, String quotationUuid, Long shiftingId) {
        Integer companyId = user.getCompanyId();
        ServiceAgreementData d = new ServiceAgreementData();
        d.setAgreementDate(LocalDate.now());
        Quotation q = null;
        Shifting s = null;
        if (StringUtils.hasText(quotationUuid)) {
            q = quotation(companyId, quotationUuid);
            if (q.getShiftingId() != null) s = support.shifting(companyId, q.getShiftingId());
        } else {
            s = support.shifting(companyId, shiftingId);
            if (s.getAcceptedQuotationId() != null) q = quotations.findById(s.getAcceptedQuotationId()).orElse(null);
        }
        if (s != null) {
            d.setShiftingId(s.getShiftingId());
            d.setCustomerName(MoveDocSupport.customerName(s));
            d.setCustomerPhone(MoveDocSupport.customerPhone(s));
            d.setCustomerEmail(s.getCustomer() == null ? null : s.getCustomer().getEmail());
            d.setCustomerAddress(s.getFromAddress());
            d.setFromCity(s.getShiftFromCity());
            d.setToCity(s.getShiftToCity());
            d.setServiceDate(s.getShiftingStartDate());
        }
        if (q != null) {
            d.setQuotationUuid(q.getUuid());
            d.setQuotationNo(q.getQuotationNo());
            if (d.getCustomerName() == null && q.getCustomerId() != null) {
                customers.findById(q.getCustomerId()).ifPresent(c -> {
                    d.setCustomerName(name(c));
                    d.setCustomerPhone(c.getMobileNo());
                    d.setCustomerEmail(c.getEmail());
                    d.setCustomerAddress(c.getBillingAddress());
                });
            }
            if (d.getFromCity() == null) d.setFromCity(q.getFromCity());
            if (d.getToCity() == null) d.setToCity(q.getToCity());
            if (q.getMoveDate() != null) d.setServiceDate(q.getMoveDate());
            for (QuotationLine l : q.getLines()) {
                if (!StringUtils.hasText(l.getDescription())) continue;
                ServiceAgreementData.ScopeLine x = new ServiceAgreementData.ScopeLine();
                x.setDescription(l.getDescription());
                x.setAmount(l.getAmount());
                d.getScope().add(x);
            }
            d.setTotalAmount(q.getGrandTotal());
            d.setAdvanceAmount(q.getAdvanceAmount());
        }
        for (OptionItem o : options.list(OptionLists.AGREEMENT_CLAUSE)) {
            ServiceAgreementData.Clause c = new ServiceAgreementData.Clause();
            c.setCode(o.getCode());
            c.setTitle(o.getLabel());
            c.setText(o.getDescription());
            d.getClauses().add(c);
        }
        return d;
    }

    @Transactional(readOnly = true)
    public ServiceAgreementData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional(readOnly = true)
    public ServiceAgreement entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    @Transactional
    public ServiceAgreementData create(LoggedInUser user, ServiceAgreementData d) {
        if (d == null) throw new IllegalArgumentException("Enter the agreement.");
        Integer companyId = user.getCompanyId();
        ServiceAgreement a = new ServiceAgreement();
        a.setUuid(UUID.randomUUID().toString());
        a.setCompanyId(companyId);
        Quotation q = StringUtils.hasText(d.getQuotationUuid()) ? quotation(companyId, d.getQuotationUuid()) : null;
        Long shiftingId = d.getShiftingId() != null ? d.getShiftingId() : (q == null ? null : q.getShiftingId());
        Shifting s = shiftingId == null ? null : support.shifting(companyId, shiftingId);
        if (q == null && s == null) throw new IllegalArgumentException("Choose the quotation or the move this agreement is for.");
        a.setQuotationId(q == null ? null : q.getQuotationId());
        a.setShiftingId(s == null ? null : s.getShiftingId());
        Long customerId = q == null ? null : q.getCustomerId();
        if (customerId == null && s != null && s.getCustomer() != null) customerId = s.getCustomer().getCustomerId();
        a.setCustomerId(customerId);
        a.setAgreementDate(d.getAgreementDate() != null ? d.getAgreementDate() : LocalDate.now());
        a.setCustomerName(trim(d.getCustomerName(), 150, "Customer name"));
        if (a.getCustomerName() == null) throw new IllegalArgumentException("Enter the customer's name.");
        a.setCustomerPhone(trim(d.getCustomerPhone(), 20, "Phone"));
        a.setCustomerEmail(trim(d.getCustomerEmail(), 150, "Email"));
        a.setCustomerAddress(trim(d.getCustomerAddress(), 500, "Address"));
        a.setFromCity(trim(d.getFromCity(), 100, "From"));
        a.setToCity(trim(d.getToCity(), 100, "To"));
        a.setServiceDate(d.getServiceDate());
        a.setScopeJson(write(scope(d.getScope())));
        if (d.getTotalAmount() != null && d.getTotalAmount().signum() < 0) throw new IllegalArgumentException("Total can't be negative.");
        if (d.getAdvanceAmount() != null && d.getAdvanceAmount().signum() < 0) throw new IllegalArgumentException("Advance can't be negative.");
        if (d.getTotalAmount() != null && d.getAdvanceAmount() != null && d.getAdvanceAmount().compareTo(d.getTotalAmount()) > 0) {
            throw new IllegalArgumentException("Advance can't be more than the total.");
        }
        a.setTotalAmount(d.getTotalAmount());
        a.setAdvanceAmount(d.getAdvanceAmount());
        a.setPaymentTerms(trim(d.getPaymentTerms(), 1000, "Payment terms"));
        List<ServiceAgreementData.Clause> clauses = clauses(d.getClauses());
        if (clauses.isEmpty()) throw new IllegalArgumentException("Add at least one term.");
        a.setClausesJson(write(clauses));
        a.setStatus(ServiceAgreement.PENDING);
        a.setCreatedBy(user.getStaffId());
        a.setCreatedAt(LocalDateTime.now());
        a.setUpdatedAt(LocalDateTime.now());
        a.setAgreementNo(numbers.nextNumber(companyId, DOC_TYPE));
        repository.save(a);
        if (a.getQuotationId() != null) {
            links.link(companyId, DocType.QUOTATION, a.getQuotationId(), DocType.SERVICE_AGREEMENT, a.getAgreementId());
        } else if (s != null && s.getAcceptedQuotationId() != null) {
            links.link(companyId, DocType.QUOTATION, s.getAcceptedQuotationId(), DocType.SERVICE_AGREEMENT, a.getAgreementId());
        }
        return toData(a);
    }

    /** A signing link for the customer (a new one replaces the old), valid 1 to 30 days (default 7). */
    @Transactional
    public ServiceAgreementData sendLink(LoggedInUser user, String uuid, Integer validDays) {
        ServiceAgreement a = load(user, uuid);
        requirePending(a);
        int days = validDays == null ? 7 : validDays;
        if (days < 1 || days > 30) throw new IllegalArgumentException("A link can stay open for 1 to 30 days.");
        a.setSignToken(newToken());
        a.setTokenExpiresAt(LocalDateTime.now().plusDays(days));
        a.setUpdatedAt(LocalDateTime.now());
        repository.save(a);
        return toData(a);
    }

    /** The customer signs on the staff phone. */
    @Transactional
    public ServiceAgreementData signInPerson(LoggedInUser user, String uuid, String signerName, MultipartFile signature) {
        ServiceAgreement a = load(user, uuid);
        requirePending(a);
        if (signature == null || signature.isEmpty()) throw new IllegalArgumentException("The customer must sign.");
        String name = trim(signerName, 150, "Name");
        sign(a, name != null ? name : a.getCustomerName(), signature, METHOD_IN_PERSON, null, "staff app (staff " + user.getStaffId() + ")");
        return toData(a);
    }

    @Transactional
    public ServiceAgreementData cancel(LoggedInUser user, String uuid, String note) {
        ServiceAgreement a = load(user, uuid);
        if (ServiceAgreement.CANCELLED.equals(a.getStatus())) throw new IllegalArgumentException("This agreement is already cancelled.");
        a.setStatus(ServiceAgreement.CANCELLED);
        a.setSignToken(null);
        a.setCancelNote(trim(note, 500, "Note"));
        a.setUpdatedAt(LocalDateTime.now());
        repository.save(a);
        return toData(a);
    }

    @Transactional(readOnly = true)
    public byte[] signature(LoggedInUser user, String uuid) {
        return support.download(load(user, uuid).getSignatureKey());
    }

    // ── Public page ─────────────────────────────────────────────────

    /** What the signing page shows. State: OPEN, SIGNED, EXPIRED or CANCELLED. */
    @Transactional(readOnly = true)
    public ServiceAgreementData.PublicView publicView(String token, String lang) {
        ServiceAgreement a = byToken(token);
        ServiceAgreementData.PublicView v = new ServiceAgreementData.PublicView();
        v.setState(state(a));
        Company co = companies.findById(a.getCompanyId()).orElse(null);
        if (co != null) {
            v.setCompanyName(StringUtils.hasText(co.getTradeName()) ? co.getTradeName() : co.getCompanyName());
            v.setCompanyPhone(co.getContactNo1() == null ? null : String.valueOf(co.getContactNo1()));
        }
        v.setAgreementNo(a.getAgreementNo());
        v.setAgreementDate(a.getAgreementDate());
        v.setCustomerName(a.getCustomerName());
        v.setFromCity(a.getFromCity());
        v.setToCity(a.getToCity());
        v.setServiceDate(a.getServiceDate());
        v.setScope(readScope(a.getScopeJson()));
        v.setTotalAmount(a.getTotalAmount());
        v.setAdvanceAmount(a.getAdvanceAmount());
        v.setPaymentTerms(a.getPaymentTerms());
        PhraseBook book = i18n.documentPhrases(lang);
        for (ServiceAgreementData.Clause c : readClauses(a.getClausesJson())) {
            ServiceAgreementData.Clause x = new ServiceAgreementData.Clause();
            x.setCode(c.getCode());
            x.setTitle(translated(book, c.getTitle()));
            x.setText(translated(book, c.getText()));
            v.getClauses().add(x);
        }
        v.setSignerName(a.getSignerName());
        v.setSignedAt(a.getSignedAt());
        return v;
    }

    /** The customer signs on the link: typed name, drawn signature (PNG) and "I agree". */
    @Transactional
    public ServiceAgreementData.PublicView publicSign(String token, ServiceAgreementData.PublicSign body, String ip, String agent) {
        ServiceAgreement a = byToken(token);
        String state = state(a);
        if ("SIGNED".equals(state)) throw new IllegalArgumentException("This agreement is already signed.");
        if (!"OPEN".equals(state)) throw new IllegalArgumentException("This link has expired. Please ask the company for a new one.");
        if (body == null || !Boolean.TRUE.equals(body.getAgree())) throw new IllegalArgumentException("Tick the box to agree to the terms.");
        String name = trim(body.getName(), 150, "Name");
        if (name == null) throw new IllegalArgumentException("Type your full name.");
        byte[] png = png(body.getSignature());
        sign(a, name, new BytesMultipartFile("signature.png", "image/png", png), METHOD_LINK, ip, agent);
        return publicView(token, null);
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Variables for templates/documents/service-agreement.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(ServiceAgreement a) {
        Map<String, Object> m = new HashMap<>();
        m.put("agreementNo", a.getAgreementNo());
        m.put("date", fmt(a.getAgreementDate()));
        m.put("quotationNo", a.getQuotationId() == null ? null : quotations.findById(a.getQuotationId()).map(Quotation::getQuotationNo).orElse(null));
        m.put("customerName", a.getCustomerName());
        m.put("customerPhone", a.getCustomerPhone());
        m.put("customerEmail", a.getCustomerEmail());
        m.put("customerAddress", a.getCustomerAddress());
        m.put("fromCity", a.getFromCity());
        m.put("toCity", a.getToCity());
        m.put("serviceDate", fmt(a.getServiceDate()));
        List<Map<String, Object>> scope = new ArrayList<>();
        for (ServiceAgreementData.ScopeLine l : readScope(a.getScopeJson())) {
            Map<String, Object> x = new HashMap<>();
            x.put("description", l.getDescription());
            x.put("amount", l.getAmount());
            scope.add(x);
        }
        m.put("scope", scope);
        m.put("totalAmount", a.getTotalAmount());
        m.put("advanceAmount", a.getAdvanceAmount());
        m.put("balanceAmount", a.getTotalAmount() == null ? null
                : a.getTotalAmount().subtract(a.getAdvanceAmount() == null ? BigDecimal.ZERO : a.getAdvanceAmount()));
        m.put("paymentTerms", a.getPaymentTerms());
        List<Map<String, Object>> clauses = new ArrayList<>();
        int n = 0;
        for (ServiceAgreementData.Clause c : readClauses(a.getClausesJson())) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("title", c.getTitle());
            x.put("text", c.getText());
            clauses.add(x);
        }
        m.put("clauses", clauses);
        boolean signed = ServiceAgreement.SIGNED.equals(a.getStatus());
        m.put("signed", signed);
        m.put("signerName", a.getSignerName());
        m.put("signedAt", a.getSignedAt() == null ? null : a.getSignedAt().format(WHEN));
        m.put("signedOnline", METHOD_LINK.equals(a.getSignMethod()));
        m.put("signerIp", a.getSignerIp());
        m.put("hash", a.getContentHash());
        m.put("signatureBase64", signed ? support.base64(a.getSignatureKey()) : null);
        Map<String, Object> vars = new HashMap<>();
        vars.put("agr", m);
        return vars;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.SERVICE_AGREEMENT);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (ServiceAgreement a : repository.findByCompanyIdAndAgreementIdIn(companyId, ids)) {
            out.put(a.getAgreementId(), new DocRef(DocType.SERVICE_AGREEMENT, null, a.getAgreementId(), a.getUuid(), a.getAgreementNo(),
                    a.getAgreementDate(), a.getStatus(), null, a.getTotalAmount()));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(a -> Objects.equals(a.getCompanyId(), companyId)).map(ServiceAgreement::getAgreementId);
    }

    /** Signed agreements of a move (for the bill-for-claim pack). */
    @Transactional(readOnly = true)
    public List<ServiceAgreement> signedForShifting(Integer companyId, Long shiftingId) {
        return repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(companyId, shiftingId).stream()
                .filter(a -> ServiceAgreement.SIGNED.equals(a.getStatus())).toList();
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void sign(ServiceAgreement a, String name, MultipartFile signature, String method, String ip, String agent) {
        String key = support.upload(signature, "service-agreement/" + a.getCompanyId() + "/" + a.getUuid() + "/", "Signature");
        a.setSignatureKey(key);
        a.setSignerName(name);
        a.setSignedAt(LocalDateTime.now());
        a.setSignMethod(method);
        a.setSignerIp(ip == null ? null : cut(ip, 64));
        a.setSignerAgent(agent == null ? null : cut(agent, 300));
        a.setContentHash(hash(a));
        a.setStatus(ServiceAgreement.SIGNED);
        a.setSignToken(null);
        a.setUpdatedAt(LocalDateTime.now());
        repository.save(a);
    }

    /** SHA-256 of what was signed: number, parties, route, price, scope, terms, signer and time. */
    static String hash(ServiceAgreement a) {
        String content = String.join("\n", Arrays.asList(
                String.valueOf(a.getAgreementNo()), String.valueOf(a.getAgreementDate()), String.valueOf(a.getCompanyId()),
                String.valueOf(a.getCustomerName()), String.valueOf(a.getCustomerPhone()), String.valueOf(a.getFromCity()),
                String.valueOf(a.getToCity()), String.valueOf(a.getServiceDate()), String.valueOf(a.getTotalAmount()),
                String.valueOf(a.getAdvanceAmount()), String.valueOf(a.getPaymentTerms()), String.valueOf(a.getScopeJson()),
                String.valueOf(a.getClausesJson()), String.valueOf(a.getSignerName()), String.valueOf(a.getSignedAt())));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    static byte[] png(String signature) {
        if (!StringUtils.hasText(signature)) throw new IllegalArgumentException("Sign in the box first.");
        String b64 = signature.trim();
        int comma = b64.indexOf(',');
        if (b64.startsWith("data:")) {
            if (!b64.startsWith("data:image/png")) throw new IllegalArgumentException("The signature must be a PNG image.");
            b64 = b64.substring(comma + 1);
        }
        if (b64.length() > 1_400_000) throw new IllegalArgumentException("The signature image is too large.");
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(b64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The signature could not be read. Please sign again.");
        }
        if (bytes.length < 100 || bytes[0] != (byte) 0x89 || bytes[1] != 'P' || bytes[2] != 'N' || bytes[3] != 'G') {
            throw new IllegalArgumentException("The signature could not be read. Please sign again.");
        }
        return bytes;
    }

    String state(ServiceAgreement a) {
        if (ServiceAgreement.SIGNED.equals(a.getStatus())) return "SIGNED";
        if (ServiceAgreement.CANCELLED.equals(a.getStatus())) return "CANCELLED";
        if (a.getTokenExpiresAt() == null || a.getTokenExpiresAt().isBefore(LocalDateTime.now())) return "EXPIRED";
        return "OPEN";
    }

    private ServiceAgreement byToken(String token) {
        if (!StringUtils.hasText(token) || token.length() > 64) throw new NoSuchElementException("Agreement not found");
        return repository.findBySignToken(token).orElseThrow(() -> new NoSuchElementException("Agreement not found"));
    }

    static String newToken() {
        StringBuilder b = new StringBuilder(32);
        for (int i = 0; i < 32; i++) b.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        return b.toString();
    }

    public String url(String token) {
        if (token == null) return null;
        String base = publicBaseUrl;
        if (!StringUtils.hasText(base) && RequestContextHolder.getRequestAttributes() != null) {
            base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        }
        return (base == null ? "" : base.replaceAll("/+$", "")) + "/public/agreement/" + token;
    }

    private static void requirePending(ServiceAgreement a) {
        if (!ServiceAgreement.PENDING.equals(a.getStatus())) throw new IllegalArgumentException("This agreement is not waiting for a signature.");
    }

    private List<ServiceAgreementData.ScopeLine> scope(List<ServiceAgreementData.ScopeLine> in) {
        List<ServiceAgreementData.ScopeLine> out = new ArrayList<>();
        if (in == null) return out;
        if (in.size() > MAX_SCOPE) throw new IllegalArgumentException("The scope can have at most " + MAX_SCOPE + " lines.");
        for (ServiceAgreementData.ScopeLine l : in) {
            if (l == null) continue;
            String desc = trim(l.getDescription(), 300, "Scope line");
            if (desc == null) continue;
            ServiceAgreementData.ScopeLine x = new ServiceAgreementData.ScopeLine();
            x.setDescription(desc);
            x.setAmount(l.getAmount());
            out.add(x);
        }
        return out;
    }

    private List<ServiceAgreementData.Clause> clauses(List<ServiceAgreementData.Clause> in) {
        List<ServiceAgreementData.Clause> out = new ArrayList<>();
        if (in == null) return out;
        if (in.size() > MAX_CLAUSES) throw new IllegalArgumentException("An agreement can have at most " + MAX_CLAUSES + " terms.");
        for (ServiceAgreementData.Clause c : in) {
            if (c == null) continue;
            String text = trim(c.getText(), 3000, "Term");
            if (text == null) continue;
            ServiceAgreementData.Clause x = new ServiceAgreementData.Clause();
            x.setCode(trim(c.getCode(), 40, "Code"));
            x.setTitle(trim(c.getTitle(), 150, "Title"));
            x.setText(text);
            out.add(x);
        }
        return out;
    }

    private static String translated(PhraseBook book, String text) {
        if (text == null) return null;
        String t = book.translate(text);
        return t != null ? t : text;
    }

    private Quotation quotation(Integer companyId, String uuid) {
        return quotations.findByUuidAndIsDeleteFalse(uuid).filter(q -> Objects.equals(q.getCompanyId(), companyId))
                .orElseThrow(() -> new NoSuchElementException("Quotation not found"));
    }

    private ServiceAgreement load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(a -> Objects.equals(a.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Agreement not found"));
    }

    private static String name(Customer c) {
        if (StringUtils.hasText(c.getDisplayName())) return c.getDisplayName().trim();
        String n = ((c.getFirstName() == null ? "" : c.getFirstName()) + " " + (c.getLastName() == null ? "" : c.getLastName())).trim();
        return n.isEmpty() ? null : n;
    }

    private static String write(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static List<ServiceAgreementData.ScopeLine> readScope(String json) {
        if (!StringUtils.hasText(json)) return new ArrayList<>();
        try {
            return JSON.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    static List<ServiceAgreementData.Clause> readClauses(String json) {
        if (!StringUtils.hasText(json)) return new ArrayList<>();
        try {
            return JSON.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static String fmt(LocalDate d) {
        return d == null ? null : d.format(DATE);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }

    ServiceAgreementData toData(ServiceAgreement a) {
        ServiceAgreementData d = new ServiceAgreementData();
        d.setUuid(a.getUuid());
        d.setAgreementNo(a.getAgreementNo());
        d.setAgreementDate(a.getAgreementDate());
        if (a.getQuotationId() != null) {
            quotations.findById(a.getQuotationId()).ifPresent(q -> {
                d.setQuotationUuid(q.getUuid());
                d.setQuotationNo(q.getQuotationNo());
            });
        }
        d.setShiftingId(a.getShiftingId());
        d.setCustomerName(a.getCustomerName());
        d.setCustomerPhone(a.getCustomerPhone());
        d.setCustomerEmail(a.getCustomerEmail());
        d.setCustomerAddress(a.getCustomerAddress());
        d.setFromCity(a.getFromCity());
        d.setToCity(a.getToCity());
        d.setServiceDate(a.getServiceDate());
        d.setScope(readScope(a.getScopeJson()));
        d.setTotalAmount(a.getTotalAmount());
        d.setAdvanceAmount(a.getAdvanceAmount());
        d.setPaymentTerms(a.getPaymentTerms());
        d.setClauses(readClauses(a.getClausesJson()));
        d.setStatus(a.getStatus());
        d.setStatusLabel(options.labelOf(OptionLists.AGREEMENT_STATUS, a.getStatus()));
        d.setSignMethod(a.getSignMethod());
        d.setSignerName(a.getSignerName());
        d.setSignedAt(a.getSignedAt());
        d.setSignerIp(a.getSignerIp());
        d.setContentHash(a.getContentHash());
        d.setSigned(ServiceAgreement.SIGNED.equals(a.getStatus()));
        if (ServiceAgreement.PENDING.equals(a.getStatus()) && a.getSignToken() != null && "OPEN".equals(state(a))) {
            d.setSignUrl(url(a.getSignToken()));
            d.setSignUrlExpiresAt(a.getTokenExpiresAt());
        }
        d.setCancelNote(a.getCancelNote());
        d.setCustomerLanguage(a.getCustomerId() == null ? null : customers.preferredLanguageOf(a.getCustomerId()).orElse(null));
        d.setCreatedAt(a.getCreatedAt());
        return d;
    }
}
