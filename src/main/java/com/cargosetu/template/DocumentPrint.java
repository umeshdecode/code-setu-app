package com.cargosetu.template;

/**
 * How one document is printed, beyond its data.
 *
 * @param language   DOCUMENT_LANGUAGE code (EN, HI, BILINGUAL); null means the company default
 * @param status     the document's status; DOC_STATUS_STAMP decides whether it gets a stamp
 * @param verifyKind kind for the verify QR (see DocumentVerifyService), null for no QR
 * @param uuid       the document's UUID, for the verify QR
 */
public record DocumentPrint(String language, String status, String verifyKind, String uuid) {

    public static DocumentPrint of(String language, String status, String verifyKind, String uuid) {
        return new DocumentPrint(language, status, verifyKind, uuid);
    }
}
