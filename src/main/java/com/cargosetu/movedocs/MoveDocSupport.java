package com.cargosetu.movedocs;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.S3StorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.Base64;
import java.util.NoSuchElementException;
import java.util.Objects;

/** Shared bits of the Phase G4c move documents: the move, its customer, images in storage. */
@Component
@Slf4j
public class MoveDocSupport {

    /** Same private bucket as POD photos and signatures. */
    static final String STORAGE = "TRIP_DOCUMENTS";

    private final ShiftingRepository shiftings;
    private final S3StorageService storage;

    public MoveDocSupport(ShiftingRepository shiftings, S3StorageService storage) {
        this.shiftings = shiftings;
        this.storage = storage;
    }

    /** The move, if it belongs to this company. */
    public Shifting shifting(Integer companyId, Long shiftingId) {
        if (shiftingId == null) throw new IllegalArgumentException("Choose the move.");
        return shiftings.findById(shiftingId)
                .filter(s -> Objects.equals(s.getCompanyId(), companyId))
                .orElseThrow(() -> new NoSuchElementException("Move not found"));
    }

    public static String customerName(Shifting s) {
        Customer c = s == null ? null : s.getCustomer();
        if (c == null) return null;
        if (StringUtils.hasText(c.getDisplayName())) return c.getDisplayName().trim();
        String n = ((c.getFirstName() == null ? "" : c.getFirstName()) + " " + (c.getLastName() == null ? "" : c.getLastName())).trim();
        return n.isEmpty() ? null : n;
    }

    public static String customerPhone(Shifting s) {
        Customer c = s == null ? null : s.getCustomer();
        return c == null || !StringUtils.hasText(c.getMobileNo()) ? null : c.getMobileNo().trim();
    }

    /** Uploads an image to the private bucket and returns its key; null for no file. */
    public String upload(MultipartFile f, String folder, String what) {
        if (f == null || f.isEmpty()) return null;
        String type = f.getContentType();
        if (type == null || !type.startsWith("image/")) throw new IllegalArgumentException(what + " must be an image.");
        if (f.getSize() > 8L * 1024 * 1024) throw new IllegalArgumentException(what + " must be under 8 MB.");
        try {
            return storage.uploadFile(f, STORAGE, folder).getS3Key();
        } catch (Exception e) {
            log.error("Upload of {} failed: {}", what, e.getMessage(), e);
            throw new IllegalStateException("Could not save the " + what.toLowerCase() + ". Please try again.");
        }
    }

    public byte[] download(String key) {
        if (!StringUtils.hasText(key)) throw new NoSuchElementException("Image not found");
        return storage.downloadFile(key, STORAGE);
    }

    /** Base64 of an image for a PDF, or null when missing or unreadable. */
    public String base64(String key) {
        if (!StringUtils.hasText(key)) return null;
        try {
            return Base64.getEncoder().encodeToString(storage.downloadFile(key, STORAGE));
        } catch (Exception e) {
            log.warn("Image {} not loaded for a PDF: {}", key, e.getMessage());
            return null;
        }
    }

    static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }
}
