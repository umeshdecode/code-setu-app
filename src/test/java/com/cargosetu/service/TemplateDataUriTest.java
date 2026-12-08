package com.cargosetu.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TemplateDataUriTest {

    @Test
    void movesImageJoinsOutOfSpel() {
        assertEquals("<img th:src=\"'data:image/png;base64,' + ${company.sealBase64}\"/>",
                TemplateService.safeDataUris("<img th:src=\"${'data:image/png;base64,' + company.sealBase64}\"/>"));
        assertEquals("<img th:src=\"'data:image/jpeg;base64,' + ${podSignatureBase64}\"/>",
                TemplateService.safeDataUris("<img th:src=\"${ 'data:image/jpeg;base64,'+podSignatureBase64 }\"/>"));
        String other = "<td th:text=\"${'Rs ' + quotation.grandTotal}\"></td>";
        assertEquals(other, TemplateService.safeDataUris(other));
    }
}
