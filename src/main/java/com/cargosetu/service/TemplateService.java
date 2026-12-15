package com.cargosetu.service;

import com.cargosetu.customer.entity.Charges;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.ExtraCharges;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.dto.QuotationDTO;
import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.model.Company;
import com.cargosetu.model.CompanyAsset;
import com.cargosetu.model.CompanyFavouriteTemplate;
import com.cargosetu.model.Template;
import com.cargosetu.repo.*;
import com.cargosetu.utils.ApplicationUtils;
import com.cargosetu.utils.IndianMoney;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.utils.SecurityUtils;
import com.cargosetu.utils.utillity.FileUtility;
import com.cargosetu.utils.utillity.PdfGenerator;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.xhtmlrenderer.pdf.ITextRenderer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.util.StringUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;



@Service
@RequiredArgsConstructor
public class TemplateService {
    private final ShiftingRepository shiftingRepository;
    private final CompanyRepository companyRepository;
    private final CompanyAssetRepository assetRepository;
    private final TemplateRepository templateRepository;
    private final CompanyService companyService;
    private final S3StorageService s3StorageService;
    private final com.cargosetu.notification.infrastructure.channel.EmailChannelSender emailChannelSender;
    private final CompanyFavouriteTemplateRepository companyFavouriteTemplateRepository;
    private final com.cargosetu.shifting.repository.ShiftInventoryItemRepository shiftInventoryItemRepository;
    private final CompanyBankDetailsRepository bankDetailsRepository;
    private final OptionListService optionListService;
    private final com.cargosetu.quotation.repository.QuotationRepository quotationRepository;
    private final com.cargosetu.lr.repository.LorryReceiptRepository lorryReceiptRepository;
    private final com.cargosetu.i18n.I18nService i18nService;
    private final com.cargosetu.verify.DocumentVerifyService verifyService;

    /** S3 config key — maps to bucket "cargosetu-uploads", folder prefix "documents/" */
    private static final String S3_CONFIG_KEY = "DOCUMENTS";

    @Autowired
    private ClientServiceRepo clientServiceRepo;
    @Autowired
    private PdfGenerator pdfGenerator;
    /** Optional so older unit tests that build this service by hand keep working. */
    @Autowired(required = false)
    private CompanyBadgeService badgeService;
    /** Optional for the same reason; letterhead templates list the branches with their phones. */
    @Autowired(required = false)
    private com.cargosetu.repo.BranchRepository branchRepository;

    public void createTemplate(MultipartFile file, Template template) {
        try {
            S3UploadResult result = s3StorageService.uploadFile(file, S3_CONFIG_KEY, "templates/");
            template.setFilePath(result.getS3Key());
        } catch (IOException e) {
            throw new RuntimeException("Failed to upload template file to S3", e);
        }
        templateRepository.save(template);
    }

    /**
     * Templates of a type that the current company may use (built-in ones and its own uploads),
     * its favourite first; without a favourite the built-in template in the default style is first.
     */
    public Page<Template> getTemplatesByType(String type, int pageNumber, int pageSize) {
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        Integer companyIdInt = ApplicationUtils.getCurrentCompanyId();
        Long companyId = companyIdInt == null ? null : companyIdInt.longValue();
        List<Template> list = new ArrayList<>(templateRepository.findUsable(type, companyId == null ? -1L : companyId));
        Long favTemplateId = companyId == null ? null : companyFavouriteTemplateRepository
                .findByCompanyIdAndTemplateType(companyId, type).map(CompanyFavouriteTemplate::getTemplateId).orElse(null);
        if (favTemplateId == null || list.stream().noneMatch(t -> Objects.equals(t.getId(), favTemplateId))) {
            String style = optionListService.defaultCode(OptionLists.TEMPLATE_STYLE);
            Long builtIn = list.stream().filter(t -> t.getCompanyId() == null && Objects.equals(style, t.getStyleCode()))
                    .map(Template::getId).findFirst().orElse(null);
            if (builtIn != null || favTemplateId != null) {
                Long fav = builtIn;
                list.forEach(t -> t.setFavoriteTemplate(Objects.equals(t.getId(), fav)));
            }
        } else {
            list.forEach(t -> t.setFavoriteTemplate(Objects.equals(t.getId(), favTemplateId)));
        }
        list.sort((a, b) -> Boolean.compare(b.isFavoriteTemplate(), a.isFavoriteTemplate()));
        int from = Math.min(list.size(), pageNumber * pageSize);
        int to = Math.min(list.size(), from + pageSize);
        return new PageImpl<>(list.subList(from, to), pageable, list.size());
    }

    /**
     * The design each of {@code types} uses when no template is asked for: the company's favourite,
     * else the built-in one in the default style. A type with no usable template is left out.
     * Only id, name, type and styleCode are filled, so the "Document designs" page stays light.
     */
    public Map<String, Template> getDefaultTemplates(List<String> types) {
        Map<String, Template> out = new LinkedHashMap<>();
        for (String type : types) {
            if (!StringUtils.hasText(type)) continue;
            String t = type.trim();
            getTemplatesByType(t, 0, 1).getContent().stream().findFirst().ifPresent(found -> {
                Template light = new Template();
                light.setId(found.getId());
                light.setName(found.getName());
                light.setType(found.getType());
                light.setStyleCode(found.getStyleCode());
                light.setCompanyId(found.getCompanyId());
                light.setIsActive(found.getIsActive());
                light.setFavoriteTemplate(true);
                out.put(t, light);
            });
        }
        return out;
    }

    /**
     * Checks that a document of {@code type} owned by {@code companyId} may use the template: same
     * type, and built-in or the company's own. Null means "the company default" and is always fine.
     */
    public void requireUsable(Long templateId, String type, Integer companyId) {
        if (templateId == null) return;
        Template t = templateRepository.findById(templateId)
                .orElseThrow(() -> new IllegalArgumentException("Design not found."));
        boolean ownOrBuiltIn = t.getCompanyId() == null || (companyId != null && t.getCompanyId().equals(companyId.longValue()));
        if (!type.equals(t.getType()) || !ownOrBuiltIn || Boolean.FALSE.equals(t.getIsActive())) {
            throw new IllegalArgumentException("This design can't be used for this document.");
        }
    }

    public void setDefaultTemplate(Long templateId) {
        Template template = templateRepository.findById(templateId)
                .orElseThrow(() -> new RuntimeException("Template not found: " + templateId));

        Integer companyIdInt = ApplicationUtils.getCurrentCompanyId();
        if (companyIdInt != null) {
            Long companyId = companyIdInt.longValue();
            Optional<CompanyFavouriteTemplate> existingFav =
                    companyFavouriteTemplateRepository.findByCompanyIdAndTemplateType(companyId, template.getType());

            CompanyFavouriteTemplate fav = existingFav.orElseGet(() -> CompanyFavouriteTemplate.builder()
                    .companyId(companyId)
                    .templateType(template.getType())
                    .createdBy(ApplicationUtils.getCurrentUser() != null ? ApplicationUtils.getCurrentUser().getStaffId() : null)
                    .build());

            fav.setTemplateId(templateId);
            fav.setUpdatedAt(LocalDateTime.now());
            companyFavouriteTemplateRepository.save(fav);
        } else {
            // Unset all favorites of this type
            Page<Template> allOfType = templateRepository.findByTypeOrderByIsFavoriteTemplateDesc(
                    template.getType(), PageRequest.of(0, 1000));
            allOfType.getContent().forEach(t -> {
                if (t.isFavoriteTemplate()) {
                    t.setFavoriteTemplate(false);
                    templateRepository.save(t);
                }
            });
            // Set the chosen one
            template.setFavoriteTemplate(true);
            templateRepository.save(template);
        }
    }

    public String getTemplateHtml(Long templateId) {
        Template tmpl = templateRepository.findById(templateId)
                .orElseThrow(() -> new RuntimeException("Template not found: " + templateId));
        try {
            if (tmpl.getFilePath() != null && !tmpl.getFilePath().isEmpty()) {
                byte[] fileBytes = s3StorageService.downloadFile(tmpl.getFilePath(), S3_CONFIG_KEY);
                return new String(fileBytes, java.nio.charset.StandardCharsets.UTF_8);
            } else {
                return tmpl.getHtmlContent();
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to read template file from S3: " + tmpl.getFilePath(), e);
        }
    }

    public byte[] generateQuotationPdf(Long shiftingId, Long templateId) throws Exception {
        Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                .orElseThrow(() -> new RuntimeException("Shifting not found: " + shiftingId));

        Customer customer = shifting.getCustomer();
        Charges charges = shifting.getCharge();

        SecurityUtils.verifyCompanyAccess(customer.getCompanyId());

        Company company = companyRepository.findById(customer.getCompanyId())
                .orElseThrow(() -> new RuntimeException("Company not found for customer"));

        CompanyDTO companyDTO = documentCompany(company);

        double subTotal = computeSubTotal(charges);
        double gstAmount = nullSafe(charges.getGstCharge());
        double grandTotal = subTotal + gstAmount;

        QuotationDTO quotationDTO = QuotationDTO.builder()
                .quoteDate(LocalDate.now())
                .subTotal(subTotal)
                .grandTotal(grandTotal)
                .tokenMoney(shifting.getTokenMoney())
                .build();

        Template tmpl;
        if (templateId != null) {
            tmpl = templateRepository.findById(templateId)
                    .orElseThrow(() -> new RuntimeException("Template not found: " + templateId));
        } else {
            Long compId = customer.getCompanyId() != null ? customer.getCompanyId().longValue() : null;
            Template found = null;
            if (compId != null) {
                Optional<CompanyFavouriteTemplate> fav = companyFavouriteTemplateRepository.findByCompanyIdAndTemplateType(compId, "QUOTATION");
                if (fav.isPresent()) {
                    found = templateRepository.findById(fav.get().getTemplateId()).orElse(null);
                }
            }
            if (found != null) {
                tmpl = found;
            } else {
                tmpl = templateRepository.findByTypeAndIsFavoriteTemplateTrue("QUOTATION")
                        .orElseGet(() -> templateRepository.findFirstByTypeOrderByIdAsc("QUOTATION")
                                .orElseThrow(() -> new RuntimeException("No active QUOTATION template in DB")));
            }
        }
        String htmlContent;
        try {
            if (tmpl.getFilePath() != null && !tmpl.getFilePath().isEmpty()) {
                byte[] fileBytes = s3StorageService.downloadFile(tmpl.getFilePath(), S3_CONFIG_KEY);
                htmlContent = new String(fileBytes, java.nio.charset.StandardCharsets.UTF_8);
            } else {
                htmlContent = tmpl.getHtmlContent();
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to read template file from S3: " + tmpl.getFilePath(), e);
        }
        String filledHtml = renderHtml(htmlContent, companyDTO, shifting, customer, charges, quotationDTO);

        byte[] bytes = pdfGenerator.generatePdf(filledHtml);
        return bytes;
    }

    public void generateAndSendQuotationPdf(Long shiftingId, Long templateId) throws Exception {
        byte[] pdf = generateQuotationPdf(shiftingId, templateId);
        
        Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                .orElseThrow(() -> new RuntimeException("Shifting not found: " + shiftingId));
        com.cargosetu.customer.entity.Customer customer = shifting.getCustomer();
        if (customer == null || customer.getEmail() == null || customer.getEmail().isEmpty()) {
            throw new RuntimeException("Customer email is missing for shifting ID: " + shiftingId);
        }
        
        com.cargosetu.model.Company company = companyRepository.findById(shifting.getCompanyId())
                .orElseThrow(() -> new RuntimeException("Company not found"));
                
        String customerName = (customer.getFirstName() != null ? customer.getFirstName() : "") + 
                              (customer.getLastName() != null ? " " + customer.getLastName() : "");
        customerName = customerName.trim();
        boolean hindi = com.cargosetu.i18n.Lang.HI.equals(com.cargosetu.i18n.Lang.normalize(customer.getPreferredLanguage()));
        if (customerName.isEmpty()) customerName = hindi ? "ग्राहक" : "Customer";

        String subject = hindi ? company.getCompanyName() + " की ओर से आपका कोटेशन"
                : "Your Quotation from " + company.getCompanyName();
        String body = hindi
                ? "प्रिय " + customerName + ",\n\n"
                    + shifting.getShiftFromCity() + " से " + shifting.getShiftToCity()
                    + " तक आपकी शिफ्टिंग का कोटेशन संलग्न है।\n\n"
                    + company.getCompanyName() + " चुनने के लिए धन्यवाद।"
                : "Dear " + customerName + ",\n\n"
                    + "Please find attached the quotation for your upcoming shifting from " 
                    + shifting.getShiftFromCity() + " to " + shifting.getShiftToCity() + ".\n\n"
                    + "Thank you for choosing " + company.getCompanyName() + ".";
                    
        String attachmentName = "Quotation-" + shiftingId + ".pdf";
        emailChannelSender.sendEmailWithAttachment(customer.getEmail(), subject, body, pdf, attachmentName);
    }

    /** Default brand colour of the built-in document templates. */
    private static final String DEFAULT_BRAND_COLOR = "#1f4e79";

    /**
     * Company details for printed documents: logo, seal (or an older STAMP upload), signature
     * and bank details, which live in their own tables.
     */
    private CompanyDTO documentCompany(Company company) {
        Integer id = company.getCompanyId();
        String seal = companyService.getAssetAsBase64(id, "SEAL");
        if (seal == null) seal = companyService.getAssetAsBase64(id, "STAMP");
        CompanyDTO dto = CompanyDTO.from(company, companyService.getAssetAsBase64(id, "LOGO"), seal);
        dto.setSignatureBase64(companyService.getAssetAsBase64(id, "SIGNATURE"));
        bankDetailsRepository.findByCompanyId(id).ifPresent(b -> {
            dto.setBankName(b.getBankName());
            dto.setAccountHolder(b.getAccountHolder());
            dto.setAccountNo(b.getAccountNo());
            dto.setIfscCode(b.getIfscCode());
            dto.setBankBranch(b.getBranchName());
        });
        String color = company.getBrandColor();
        dto.setBrandColor(color != null && color.trim().matches("#[0-9A-Fa-f]{6}") ? color.trim() : DEFAULT_BRAND_COLOR);
        return dto;
    }

    /** Name of the built-in quotation template that renders saved quotations (lines and GST split). */
    public static final String STANDARD_QUOTATION_TEMPLATE = "Standard quotation (GST)";

    /**
     * Renders a saved quotation (Phase C). Template order: the one asked for, the company's
     * favourite, the built-in standard, then any global quotation template. {@code variables}
     * carries quotation, lines, customer, shifting and a legacy {@code charges} map so older
     * templates keep rendering.
     */
    public byte[] renderQuotationRecord(Integer companyId, Long templateId, Map<String, Object> variables) throws Exception {
        return renderDocument(companyId, "QUOTATION", STANDARD_QUOTATION_TEMPLATE, templateId, variables);
    }

    public byte[] renderQuotationRecord(Integer companyId, Long templateId, Map<String, Object> variables,
                                        com.cargosetu.template.DocumentPrint print) throws Exception {
        return renderDocument(companyId, "QUOTATION", STANDARD_QUOTATION_TEMPLATE, templateId, variables, print);
    }

    /** Names of the built-in LR and challan templates (Phase D). */
    public static final String STANDARD_LR_TEMPLATE = "Standard LR";
    public static final String STANDARD_CHALLAN_TEMPLATE = "Standard truck hire challan";

    /**
     * Renders a saved document record to PDF with the company's branding. Template order: the one
     * asked for, the company's favourite for {@code type}, the built-in {@code standardName}, then
     * any global template of that type.
     */
    public byte[] renderDocument(Integer companyId, String type, String standardName, Long templateId,
                                 Map<String, Object> variables) throws Exception {
        return renderDocument(companyId, type, standardName, templateId, variables, null);
    }

    /**
     * Same, plus how to print it: language (EN, HI, BILINGUAL; null = the company default),
     * a status stamp and the verify QR. Built-in templates get "Page x of y" on A4 pages.
     */
    public byte[] renderDocument(Integer companyId, String type, String standardName, Long templateId,
                                 Map<String, Object> variables, com.cargosetu.template.DocumentPrint print) throws Exception {
        SecurityUtils.verifyCompanyAccess(companyId);
        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new RuntimeException("Company not found"));
        CompanyDTO companyDTO = documentCompany(company);

        Template tmpl = null;
        if (templateId != null) {
            tmpl = templateRepository.findById(templateId)
                    .filter(t -> t.getCompanyId() == null || t.getCompanyId().equals(companyId.longValue()))
                    .orElseThrow(() -> new RuntimeException("Template not found: " + templateId));
        }
        if (tmpl == null) {
            tmpl = companyFavouriteTemplateRepository
                    .findByCompanyIdAndTemplateType(companyId.longValue(), type)
                    .flatMap(f -> templateRepository.findById(f.getTemplateId()))
                    .orElse(null);
        }
        String defaultStyle = optionListService.defaultCode(OptionLists.TEMPLATE_STYLE);
        if (tmpl == null && defaultStyle != null) {
            tmpl = templateRepository.findFirstByTypeAndStyleCodeAndCompanyIdIsNull(type, defaultStyle).orElse(null);
        }
        if (tmpl == null) {
            tmpl = (standardName == null ? Optional.<Template>empty() : templateRepository.findFirstByTypeAndNameAndCompanyIdIsNull(type, standardName))
                    .or(() -> templateRepository.findByTypeAndIsFavoriteTemplateTrue(type))
                    .or(() -> templateRepository.findFirstByTypeOrderByIdAsc(type))
                    .orElseThrow(() -> new RuntimeException("No active " + type + " template in DB"));
        }
        String htmlContent;
        if (tmpl.getFilePath() != null && !tmpl.getFilePath().isEmpty()) {
            byte[] fileBytes = s3StorageService.downloadFile(tmpl.getFilePath(), S3_CONFIG_KEY);
            htmlContent = new String(fileBytes, java.nio.charset.StandardCharsets.UTF_8);
        } else {
            htmlContent = tmpl.getHtmlContent();
        }
        Context ctx = new Context();
        ctx.setVariable("inr", new IndianMoney());
        ctx.setVariable("company", companyDTO);
        ctx.setVariable("extras", java.util.Collections.emptyList());
        // Phase G3: header badges and the watermark.
        ctx.setVariable("badges", badgeService == null ? List.of() : badgeService.forDocument(companyId));
        ctx.setVariable("watermark", watermark(company, companyDTO));
        ctx.setVariable("branches", documentBranches(companyId));
        // Built-in templates hold every style; the template row's style code picks one (s-classic, s-modern...).
        String style = tmpl.getStyleCode() != null ? tmpl.getStyleCode() : (defaultStyle != null ? defaultStyle : "MODERN");
        ctx.setVariable("docStyle", "s-" + style.toLowerCase(java.util.Locale.ROOT));
        String docLang = com.cargosetu.i18n.DocumentLocalizer.normalize(
                print != null && print.language() != null ? print.language() : company.getDocumentLanguage());
        ctx.setVariable("docLang", docLang);
        boolean unregistered = isUnregistered(company);
        ctx.setVariable("unregistered", unregistered);
        ctx.setVariable("gstDeclaration", gstDeclaration(company, type, unregistered));
        ctx.setVariable("stamp", print == null ? null : stamp(print.status()));
        ctx.setVariable("verifyQrBase64", print == null || print.verifyKind() == null ? null
                : verifyService.qrBase64(print.verifyKind(), print.uuid()));
        for (Map.Entry<String, Object> e : variables.entrySet()) {
            ctx.setVariable(e.getKey(), e.getValue());
        }
        String html = renderTemplate(htmlContent, ctx);
        html = com.cargosetu.i18n.DocumentLocalizer.localize(html, i18nService.documentPhrases(com.cargosetu.i18n.Lang.HI), docLang);
        String footer = com.cargosetu.i18n.DocumentLocalizer.EN.equals(docLang) ? PdfGenerator.FOOTER_EN : PdfGenerator.FOOTER_NUMBERS;
        return pdfGenerator.generateDocumentPdf(html, footer);
    }

    /** Active branches, head office first, as {name, city, phone, address, headOffice} for letterheads. */
    List<Map<String, Object>> documentBranches(Integer companyId) {
        if (branchRepository == null || companyId == null) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (com.cargosetu.model.Branch b : branchRepository.findAllByCompanyIdAndActiveTrueOrderByHeadOfficeDescBranchNameAsc(companyId.longValue())) {
            Map<String, Object> m = new HashMap<>();
            m.put("name", b.getBranchName());
            m.put("city", blankToNull(b.getCity()));
            m.put("phone", blankToNull(b.getMobile()));
            m.put("headOffice", Boolean.TRUE.equals(b.getHeadOffice()));
            String addr = java.util.stream.Stream.of(b.getAddressLine1(), b.getAddressLine2(), b.getCity(),
                            b.getPincode() == null || b.getPincode().isBlank() ? null : "- " + b.getPincode())
                    .filter(x -> x != null && !x.isBlank()).map(String::trim)
                    .collect(java.util.stream.Collectors.joining(", ")).replace(", - ", " - ");
            m.put("address", addr.isEmpty() ? null : addr);
            out.add(m);
        }
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Not registered under GST: prints a plain Bill or Estimate with no GST fields. */
    public boolean isUnregistered(Company company) {
        if (company.getGstRegType() != null && !company.getGstRegType().isBlank()) {
            return !optionListService.requiresGstin(company.getGstRegType());
        }
        return company.getGstNumber() == null || company.getGstNumber().isBlank();
    }

    /** GST_DECLARATION text for the document: "not registered", or the GTA forward-charge declaration on invoices. */
    private String gstDeclaration(Company company, String type, boolean unregistered) {
        String code = null;
        if (unregistered) {
            code = "UNREGISTERED";
        } else if ("INVOICE".equals(type) && company.getGtaTaxMode() != null
                && optionListService.isGtaBusiness(company.getBusinessType())) {
            code = "GTA_" + company.getGtaTaxMode();
        }
        if (code == null) return null;
        return optionListService.find(OptionLists.GST_DECLARATION, code)
                .map(o -> o.getDescription() != null ? o.getDescription() : o.getLabel())
                .orElse(null);
    }

    /** {text} or {logo} for the company's WATERMARK_MODE, or null for none. */
    Map<String, Object> watermark(Company company, CompanyDTO dto) {
        String mode = company.getWatermarkMode();
        if (mode == null || mode.isBlank()) return null;
        var meta = optionListService.meta(OptionLists.WATERMARK_MODE, mode);
        Map<String, Object> m = new HashMap<>();
        m.put("logo", null);
        m.put("text", null);
        if (meta.path("logo").asBoolean(false)) {
            if (dto.getLogoBase64() == null) return null;
            m.put("logo", dto.getLogoBase64());
            return m;
        }
        String text = meta.path("text").asText(null);
        if (text == null || text.isBlank()) return null;
        m.put("text", text);
        return m;
    }

    /** {label, color} of the DOC_STATUS_STAMP for a status, or null when that status gets no stamp. */
    private Map<String, Object> stamp(String status) {
        if (status == null) return null;
        return optionListService.find(OptionLists.DOC_STATUS_STAMP, status).map(o -> {
            Map<String, Object> m = new HashMap<>();
            m.put("label", o.getLabel());
            m.put("color", OptionListService.parseMeta(o).path("color").asText("rgba(200,0,0,.16)"));
            return m;
        }).orElse(null);
    }

    /** Sends a quotation PDF to the customer's email. */
    public void emailQuotationPdf(String to, String companyName, String quotationNo, byte[] pdf) throws Exception {
        emailQuotationPdf(to, companyName, quotationNo, pdf, null);
    }

    /** Emails the quotation in the customer's language (EN / HI). */
    public void emailQuotationPdf(String to, String companyName, String quotationNo, byte[] pdf, String language) throws Exception {
        boolean hindi = com.cargosetu.i18n.Lang.HI.equals(com.cargosetu.i18n.Lang.normalize(language));
        String safeCompany = org.springframework.web.util.HtmlUtils.htmlEscape(companyName == null ? "" : companyName);
        String subject = hindi
                ? companyName + " से कोटेशन " + quotationNo
                : "Quotation " + quotationNo + " from " + companyName;
        String body = hindi
                ? "<p>प्रिय ग्राहक,</p><p>कोटेशन " + quotationNo + " इस ईमेल के साथ संलग्न है।</p><p>सादर,<br/>" + safeCompany + "</p>"
                : "<p>Dear Customer,</p><p>Please find attached quotation " + quotationNo
                + ".</p><p>Regards,<br/>" + safeCompany + "</p>";
        emailChannelSender.sendEmailWithAttachment(to, subject, body, pdf, "Quotation-" + quotationNo.replace('/', '-') + ".pdf");
    }

    private String renderHtml(String htmlTemplate, CompanyDTO company, Shifting shifting, Customer customer, Charges charges, QuotationDTO quotation) {

        Context ctx = new Context();
        ctx.setVariable("inr", new IndianMoney());

        Map<String, Object> customerMap = getCustomerMap(customer);

        Map<String, Object> shiftingMap = getShiftingMap(shifting);

        Map<String, Object> chargesMap = getChargesMap(charges);

        ctx.setVariable("company", company);
        ctx.setVariable("customer", customerMap);
        ctx.setVariable("shifting", shiftingMap);
        ctx.setVariable("charges", chargesMap);
        ctx.setVariable("quotation", quotation);
        ctx.setVariable("extras", charges.getExtraCharges());


        return renderTemplate(htmlTemplate, ctx);
    }

    private String renderHtml(String htmlTemplate, CompanyDTO company, Shifting shifting, Customer customer, Charges charges, QuotationDTO quotation, Map<String, Object> variableMap) {

        Context ctx = new Context();
        ctx.setVariable("inr", new IndianMoney());

        Map<String, Object> customerMap = getCustomerMap(customer);

        Map<String, Object> shiftingMap = getShiftingMap(shifting);

        Map<String, Object> chargesMap = getChargesMap(charges);

        ctx.setVariable("company", company);
        ctx.setVariable("customer", customerMap);
        ctx.setVariable("shifting", shiftingMap);
        ctx.setVariable("charges", chargesMap);
        ctx.setVariable("quotation", quotation);
        ctx.setVariable("extras", charges.getExtraCharges());

        if (Objects.nonNull(variableMap)) {
            for (Map.Entry<String, Object> entry : variableMap.entrySet()) {
                ctx.setVariable(entry.getKey(), entry.getValue());
            }
        }
        return renderTemplate(htmlTemplate, ctx);
    }

    private static Map<String, Object> getChargesMap(Charges charges) {
        Map<String, Object> chargesMap = new HashMap<>();
        chargesMap.put("transportCharge", charges.getTransportCharge());
        chargesMap.put("packingCharge", charges.getPackingCharge());
        chargesMap.put("loadingCharge", charges.getLoadingCharge());
        chargesMap.put("unloadingCharge", charges.getUnloadingCharge());
        chargesMap.put("unpackingCharge", charges.getUnpackingCharge());
        chargesMap.put("carTransportCharge", charges.getCarTransportCharge());
        chargesMap.put("riskInsureCharge", charges.getRiskInsureCharge());
        chargesMap.put("storageCharge", charges.getStorageCharge());
        chargesMap.put("statisticalCharge", charges.getStatisticalCharge());
        chargesMap.put("serviceCharge", charges.getServiceCharge());
        chargesMap.put("serviceRate", charges.getServiceRate());
        chargesMap.put("gstRate", charges.getGstRate());
        chargesMap.put("gstCharge", charges.getGstCharge());
        return chargesMap;
    }

    private static Map<String, Object> getShiftingMap(Shifting shifting) {
        Map<String, Object> shiftingMap = new HashMap<>();
        shiftingMap.put("shiftingId", shifting.getShiftingId());
        shiftingMap.put("fromAddress", shifting.getFromAddress());
        shiftingMap.put("toAddress", shifting.getToAddress());
        shiftingMap.put("fromCity", shifting.getShiftFromCity());
        shiftingMap.put("toCity", shifting.getShiftToCity());
        shiftingMap.put("shiftingStartDate", shifting.getShiftingStartDate() != null
                ? shifting.getShiftingStartDate().toString() : null);
        shiftingMap.put("shiftReachedDate", shifting.getShiftReachedDate() != null
                ? shifting.getShiftReachedDate().toString() : null);
        return shiftingMap;
    }

    private static Map<String, Object> getCustomerMap(Customer customer) {
        Map<String, Object> customerMap = new HashMap<>();
        customerMap.put("firstName", customer.getFirstName());
        customerMap.put("lastName", customer.getLastName());
        customerMap.put("mobileNo", customer.getMobileNo());
        customerMap.put("workEmail", customer.getWorkEmail());
        customerMap.put("uid", customer.getUuid());
        return customerMap;
    }

    /**
     * {@code ${'data:image/png;base64,' + company.logoBase64}} makes SpEL join the strings, and SpEL
     * refuses results over 100,000 characters, so a large logo, seal or signature broke the PDF.
     * Templates (also ones saved in the database) are rewritten to let Thymeleaf join them instead.
     */
    static final java.util.regex.Pattern SPEL_DATA_URI = java.util.regex.Pattern.compile(
            "\\$\\{\\s*'(data:[^']*)'\\s*\\+\\s*([A-Za-z_][\\w.]*)\\s*\\}");

    static String safeDataUris(String html) {
        if (html == null) return null;
        return SPEL_DATA_URI.matcher(html).replaceAll(m ->
                java.util.regex.Matcher.quoteReplacement("'" + m.group(1) + "' + ${" + m.group(2) + "}"));
    }

    private String renderTemplate(String html, Context ctx) {
        return buildStringEngine().process(safeDataUris(html), ctx);
    }

    private SpringTemplateEngine buildStringEngine() {
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCacheable(false);
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    @Deprecated
    private byte[] htmlToPdf(String html) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ITextRenderer renderer = new ITextRenderer();
            renderer.setDocumentFromString(html);
            renderer.layout();
            renderer.createPDF(out);
            return out.toByteArray();
        }
    }

    private byte[] htmlToPdfConverter(String html) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.withHtmlContent(html, null);
            builder.toStream(out);
            builder.useSVGDrawer(new BatikSVGDrawer());
            builder.run();
            return out.toByteArray();
        }
    }

    private double computeSubTotal(Charges c) {
        double s = 0;
        s += nullSafe(c.getTransportCharge());
        s += nullSafe(c.getPackingCharge());
        s += nullSafe(c.getLoadingCharge());
        s += nullSafe(c.getUnloadingCharge());
        s += nullSafe(c.getUnpackingCharge());
        s += nullSafe(c.getCarTransportCharge());
        s += nullSafe(c.getRiskInsureCharge());
        s += nullSafe(c.getStorageCharge());
        s += nullSafe(c.getStatisticalCharge());
        s += nullSafe(c.getServiceCharge());
        if (c.getExtraCharges() != null)
            for (var ex : c.getExtraCharges()) s += nullSafe(ex.getChargeValue());
        return s;
    }

    private double nullSafe(Double v) {
        return v == null ? 0.0 : v;
    }

    public byte[] generateInvoiceHtml(Long shiftingId) throws Exception {
        try {
            Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                    .orElseThrow(() -> new RuntimeException("Shifting not found: " + shiftingId));

            Customer customer = shifting.getCustomer();
            Charges charges = shifting.getCharge();

            SecurityUtils.verifyCompanyAccess(customer.getCompanyId());

            Company company = companyRepository.findById(customer.getCompanyId())
                    .orElseThrow(() -> new RuntimeException("Company not found for customer"));

            CompanyDTO companyDTO = documentCompany(company);

            double subTotal = computeSubTotal(charges);
            double gstAmount = nullSafe(charges.getGstCharge());
            double grandTotal = subTotal + gstAmount;

            QuotationDTO quotation = QuotationDTO.builder()
                    .quoteDate(LocalDate.now())
                    .subTotal(subTotal)
                    .grandTotal(grandTotal)
                    .tokenMoney(null)
                    .build();

            Context ctx = new Context();
            ctx.setVariable("inr", new IndianMoney());

            Template tmpl = templateRepository.findFirstByTypeOrderByIdAsc("INVOICE").orElseThrow(() -> new RuntimeException("No active Invoice template "));
            String htmlContent;
            try {
                if (tmpl.getFilePath() != null && !tmpl.getFilePath().isEmpty()) {
                    byte[] fileBytes = s3StorageService.downloadFile(tmpl.getFilePath(), S3_CONFIG_KEY);
                    htmlContent = new String(fileBytes, java.nio.charset.StandardCharsets.UTF_8);
                } else {
                    htmlContent = tmpl.getHtmlContent();
                }
            } catch (Exception e) {
                throw new RuntimeException("Failed to read template file from S3: " + tmpl.getFilePath(), e);
            }
            Map<String, Object> variableMap = new HashMap<>();
            variableMap.put("invoiceNo", "INV-" + shiftingId + "-2026");
            variableMap.put("invoiceDate", LocalDate.now());
            variableMap.put("dueDate", LocalDate.now().plusDays(7));
            variableMap.put("subTotal", subTotal);
            variableMap.put("grandTotal", grandTotal);
            String filledHtml = renderHtml(htmlContent, companyDTO, shifting, customer, charges, quotation, variableMap);

            byte[] bytes = pdfGenerator.generatePdf(filledHtml);
            return bytes;
        } catch (ForbiddenAccessException e) {
            throw e;
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
        return null;
    }

    /**
     * Packing list PDF of a shifting: one row per inventory item with its tag number, room,
     * packing materials, condition (PACKING_CONDITION short code), value and a delivery tick box.
     */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public byte[] generatePackingListPdf(Long shiftingId, Long templateId) throws Exception {
        return generatePackingListPdf(shiftingId, templateId, null);
    }

    /** {@code lang}: EN, HI or BILINGUAL; null uses the company's document language. */
    public byte[] generatePackingListPdf(Long shiftingId, Long templateId, String lang) throws Exception {
        Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                .orElseThrow(() -> new RuntimeException("Shifting not found"));
        Customer customer = shifting.getCustomer();
        Integer companyId = shifting.getCompanyId() != null ? shifting.getCompanyId() : customer.getCompanyId();
        SecurityUtils.verifyCompanyAccess(companyId);
        return renderDocument(companyId, "PACKING_LIST", null, templateId, packingListVariables(shifting),
                com.cargosetu.template.DocumentPrint.of(lang, null, null, null));
    }

    /** Box label sheet of a shifting: one sticker per package (Phase G3). */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public byte[] generateBoxLabelsPdf(Long shiftingId, String lang) throws Exception {
        Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                .orElseThrow(() -> new RuntimeException("Shifting not found"));
        Customer customer = shifting.getCustomer();
        Integer companyId = shifting.getCompanyId() != null ? shifting.getCompanyId() : customer.getCompanyId();
        SecurityUtils.verifyCompanyAccess(companyId);
        return renderDocument(companyId, "BOX_LABELS", null, null, boxLabelVariables(shifting),
                com.cargosetu.template.DocumentPrint.of(lang, null, null, null));
    }

    /** Most stickers on one sheet run, so a mistyped quantity can't make thousands of pages. */
    static final int MAX_LABELS = 500;

    Map<String, Object> boxLabelVariables(Shifting shifting) {
        Map<String, Object> vars = packingListVariables(shifting);
        @SuppressWarnings("unchecked") Map<String, Object> list = (Map<String, Object>) vars.get("packingList");
        @SuppressWarnings("unchecked") List<Map<String, Object>> groups = (List<Map<String, Object>>) vars.get("roomGroups");
        // Words that mark a package fragile; other stickers get a tick box the packer can mark.
        List<String> fragileWords = List.of("glass", "fragile", "mirror", "crockery", "tv", "television", "idol", "showpiece", "lamp");
        List<Map<String, Object>> labels = new ArrayList<>();
        int box = 0;
        for (Map<String, Object> g : groups) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> items = (List<Map<String, Object>>) g.get("items");
            for (Map<String, Object> it : items) {
                int qty = (Integer) it.get("quantity");
                String name = (String) it.get("itemName");
                String text = ((name == null ? "" : name) + " " + (it.get("category") == null ? "" : it.get("category"))
                        + " " + (it.get("packing") == null ? "" : it.get("packing"))).toLowerCase(java.util.Locale.ROOT);
                boolean fragile = fragileWords.stream().anyMatch(w -> java.util.Arrays.asList(text.split("[^a-z]+")).contains(w));
                for (int i = 1; i <= qty && labels.size() < MAX_LABELS; i++) {
                    box++;
                    String tag = (String) it.get("tagNo");
                    String boxNo = tag != null && !tag.isBlank() ? (qty > 1 ? tag + "-" + i : tag) : String.valueOf(box);
                    Map<String, Object> l = new HashMap<>();
                    l.put("boxNo", boxNo);
                    l.put("part", qty > 1 ? i + "/" + qty : null);
                    l.put("itemName", name);
                    l.put("room", "Other items".equals(g.get("name")) ? null : g.get("name"));
                    l.put("fragile", fragile);
                    l.put("barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64(boxNo, 240, 44));
                    labels.add(l);
                }
            }
        }
        Map<String, Object> info = new HashMap<>();
        info.put("customerName", list.get("customerName"));
        info.put("fromCity", list.get("fromCity"));
        info.put("toCity", list.get("toCity"));
        info.put("lrNo", list.get("lrNo"));
        Map<String, Object> out = new HashMap<>();
        out.put("labels", labels);
        out.put("labelInfo", info);
        return out;
    }

    Map<String, Object> packingListVariables(Shifting shifting) {
        Customer customer = shifting.getCustomer();
        List<com.cargosetu.shifting.entity.ShiftInventoryItem> items =
                shiftInventoryItemRepository.findByShifting_ShiftingIdOrderByIdAsc(shifting.getShiftingId());
        List<com.cargosetu.model.OptionItem> conditions = optionListService.list(OptionLists.PACKING_CONDITION);

        List<Map<String, Object>> rows = new ArrayList<>();
        int packages = 0;
        double value = 0;
        double totalCft = 0;
        boolean anyCft = false;
        String fallbackType = optionListService.defaultCode(OptionLists.ITEM_VOLUME);
        java.util.Set<String> rooms = new java.util.LinkedHashSet<>();
        // Phase G3: items grouped by room, in the order rooms first appear.
        Map<String, Map<String, Object>> groups = new java.util.LinkedHashMap<>();
        for (var it : items) {
            Map<String, Object> r = new HashMap<>();
            int qty = it.getQuantity() == null || it.getQuantity() < 1 ? 1 : it.getQuantity();
            r.put("tagNo", it.getPackageNumber());
            r.put("room", it.getRoomName());
            r.put("itemName", it.getItemName());
            r.put("category", it.getCategory());
            r.put("quantity", qty);
            String packing = it.getShiftInventoryPackagings() == null ? null : it.getShiftInventoryPackagings().stream()
                    .map(pk -> pk.getPackagingMaterial() == null ? null : pk.getPackagingMaterial().getMaterialName())
                    .filter(n -> n != null && !n.isBlank()).distinct().reduce((x, y) -> x + " + " + y).orElse(null);
            r.put("packing", packing);
            com.cargosetu.model.OptionItem cond = conditionOf(conditions, it.getConditionStatus());
            r.put("conditionCode", cond != null ? OptionListService.parseMeta(cond).path("short").asText(cond.getCode())
                    : (it.getConditionStatus() == null ? "" : it.getConditionStatus()));
            r.put("conditionLabel", cond != null ? cond.getLabel() : it.getConditionStatus());
            r.put("remarks", it.getRemarks());
            r.put("value", it.getDeclaredValue());
            r.put("unloaded", Boolean.TRUE.equals(it.getUnloaded()));
            Double one = it.getCft();
            if (one == null) {
                String type = it.getItemType() != null && !it.getItemType().isBlank() ? it.getItemType() : fallbackType;
                var v = type == null ? null : optionListService.meta(OptionLists.ITEM_VOLUME, type).path("cft");
                if (v != null && v.isNumber()) one = v.asDouble();
            }
            Double cft = one == null ? null : Math.round(one * qty * 10) / 10.0;
            r.put("cft", cft);
            r.put("photo", photoSrc(it));
            rows.add(r);
            packages += qty;
            if (it.getDeclaredValue() != null) value += it.getDeclaredValue();
            if (cft != null) { totalCft += cft; anyCft = true; }
            if (it.getRoomName() != null) rooms.add(it.getRoomName());
            String room = it.getRoomName() == null || it.getRoomName().isBlank() ? "Other items" : it.getRoomName().trim();
            Map<String, Object> g = groups.computeIfAbsent(room.toLowerCase(java.util.Locale.ROOT), k -> {
                Map<String, Object> n = new HashMap<>();
                n.put("name", room);
                n.put("items", new ArrayList<Map<String, Object>>());
                n.put("packages", 0);
                n.put("cft", 0d);
                return n;
            });
            @SuppressWarnings("unchecked") List<Map<String, Object>> gi = (List<Map<String, Object>>) g.get("items");
            gi.add(r);
            g.put("packages", (Integer) g.get("packages") + qty);
            if (cft != null) g.put("cft", Math.round(((Double) g.get("cft") + cft) * 10) / 10.0);
        }
        int serial = 0;
        for (Map<String, Object> g : groups.values()) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> gi = (List<Map<String, Object>>) g.get("items");
            for (Map<String, Object> r : gi) r.put("serial", ++serial);
        }
        List<Map<String, Object>> legend = new ArrayList<>();
        for (var c : conditions) {
            legend.add(Map.of("code", OptionListService.parseMeta(c).path("short").asText(c.getCode()), "label", c.getLabel()));
        }

        Map<String, Object> list = new HashMap<>();
        String name = customer.getDisplayName() != null && !customer.getDisplayName().isBlank() ? customer.getDisplayName()
                : ((customer.getFirstName() == null ? "" : customer.getFirstName()) + " " + (customer.getLastName() == null ? "" : customer.getLastName())).trim();
        list.put("customerName", name);
        list.put("customerMobile", customer.getMobileNo());
        list.put("fromAddress", joinAddress(shifting.getFromAddress(), shifting.getFromArea(), shifting.getShiftFromCity(), shifting.getFromPincode()));
        list.put("toAddress", joinAddress(shifting.getToAddress(), shifting.getToArea(), shifting.getShiftToCity(), shifting.getToPincode()));
        list.put("fromFloor", floorText(shifting.getFromFloor(), shifting.getFromLift()));
        list.put("toFloor", floorText(shifting.getToFloor(), shifting.getToLift()));
        list.put("fromCity", shifting.getShiftFromCity());
        list.put("toCity", shifting.getShiftToCity());
        list.put("moveDate", shifting.getShiftingStartDate() == null ? null
                : shifting.getShiftingStartDate().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy")));
        list.put("listNo", "PKL-" + shifting.getShiftingId());
        com.cargosetu.quotation.entity.Quotation q = shifting.getAcceptedQuotationId() != null
                ? quotationRepository.findById(shifting.getAcceptedQuotationId()).orElse(null)
                : quotationRepository.findFirstByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(shifting.getShiftingId()).orElse(null);
        list.put("quotationNo", q == null ? null : q.getQuotationNo());
        var lr = lorryReceiptRepository.findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(shifting.getShiftingId())
                .stream().filter(l -> l.getLrNo() != null).findFirst().orElse(null);
        list.put("lrNo", lr == null ? null : lr.getLrNo());
        list.put("vehicleNo", lr == null ? null : lr.getVehicleNo());
        list.put("itemCount", rows.size());
        list.put("packageCount", packages);
        list.put("roomCount", rooms.size());
        list.put("declaredValue", java.math.BigDecimal.valueOf(value));
        list.put("totalCft", anyCft ? Math.round(totalCft * 10) / 10.0 : null);
        list.put("hasPhotos", rows.stream().anyMatch(r -> r.get("photo") != null));

        Map<String, Object> vars = new HashMap<>();
        vars.put("packingList", list);
        vars.put("items", rows);
        vars.put("roomGroups", new ArrayList<>(groups.values()));
        vars.put("conditions", legend);
        // Older uploaded packing list templates read these.
        vars.put("customer", getCustomerMap(customer));
        vars.put("shifting", getShiftingMap(shifting));
        vars.put("totalItems", rows.size());
        return vars;
    }

    /** First photo of an item usable in a PDF: an https URL or a data URI; storage keys are skipped. */
    static String photoSrc(com.cargosetu.shifting.entity.ShiftInventoryItem it) {
        if (it.getShiftInventoryPhotos() == null) return null;
        for (var p : it.getShiftInventoryPhotos()) {
            String u = p.getPhotoUrl();
            if (u == null) continue;
            u = u.trim();
            if (u.startsWith("https://") || u.startsWith("data:image/")) return u;
        }
        return null;
    }

    /** Matches a stored condition (a code, or a label typed by older app versions) to PACKING_CONDITION. */
    static com.cargosetu.model.OptionItem conditionOf(List<com.cargosetu.model.OptionItem> conditions, String stored) {
        if (stored == null || stored.isBlank()) return null;
        String s = stored.trim();
        return conditions.stream().filter(c -> c.getCode().equalsIgnoreCase(s) || c.getLabel().equalsIgnoreCase(s)
                        || c.getCode().equalsIgnoreCase(s.replace(' ', '_')))
                .findFirst().orElse(null);
    }

    private static String joinAddress(String... parts) {
        String joined = String.join(", ", java.util.Arrays.stream(parts).filter(p -> p != null && !p.isBlank()).distinct().toList());
        return joined.isEmpty() ? null : joined;
    }

    private static String floorText(Integer floor, Boolean lift) {
        if (floor == null && lift == null) return null;
        String f = floor == null ? "" : (floor == 0 ? "Ground floor" : ordinal(floor) + " floor");
        String l = lift == null ? "" : (lift ? "lift" : "no lift");
        return f.isEmpty() ? l : (l.isEmpty() ? f : f + ", " + l);
    }

    private static String ordinal(int n) {
        int m = n % 100;
        String suf = (m >= 11 && m <= 13) ? "th" : switch (n % 10) { case 1 -> "st"; case 2 -> "nd"; case 3 -> "rd"; default -> "th"; };
        return n + suf;
    }

    public void generateAndSendPackingListPdf(Long shiftingId, Long templateId) throws Exception {
        byte[] pdf = generatePackingListPdf(shiftingId, templateId);

        Shifting shifting = shiftingRepository.findShiftingWithCustomerAndCharges(shiftingId)
                .orElseThrow(() -> new RuntimeException("Shifting not found: " + shiftingId));
        Customer customer = shifting.getCustomer();
        if (customer == null || (customer.getWorkEmail() == null && customer.getEmail() == null)) {
            throw new RuntimeException("Customer email is missing for shifting ID: " + shiftingId);
        }

        String recipientEmail = customer.getWorkEmail() != null && !customer.getWorkEmail().isEmpty()
                ? customer.getWorkEmail() : customer.getEmail();

        Company company = companyRepository.findById(shifting.getCompanyId() != null ? shifting.getCompanyId() : customer.getCompanyId())
                .orElseThrow(() -> new RuntimeException("Company not found"));

        String customerName = (customer.getFirstName() != null ? customer.getFirstName() : "") +
                              (customer.getLastName() != null ? " " + customer.getLastName() : "");
        customerName = customerName.trim();
        boolean hindi = com.cargosetu.i18n.Lang.HI.equals(com.cargosetu.i18n.Lang.normalize(customer.getPreferredLanguage()));
        if (customerName.isEmpty()) customerName = hindi ? "ग्राहक" : "Customer";

        String subject = hindi ? company.getCompanyName() + " की ओर से पैकिंग लिस्ट"
                : "Packaging List from " + company.getCompanyName();
        String body = hindi
                ? "प्रिय " + customerName + ",\n\n"
                    + shifting.getShiftFromCity() + " से " + shifting.getShiftToCity()
                    + " तक आपकी शिफ्टिंग की पैकिंग लिस्ट संलग्न है।\n\n"
                    + company.getCompanyName() + " चुनने के लिए धन्यवाद।"
                : "Dear " + customerName + ",\n\n"
                    + "Please find attached the packaging list for your upcoming relocation move from "
                    + shifting.getShiftFromCity() + " to " + shifting.getShiftToCity() + ".\n\n"
                    + "Thank you for choosing " + company.getCompanyName() + ".";

        String attachmentName = "PackingList-" + shiftingId + ".pdf";
        emailChannelSender.sendEmailWithAttachment(recipientEmail, subject, body, pdf, attachmentName);
    }


}
