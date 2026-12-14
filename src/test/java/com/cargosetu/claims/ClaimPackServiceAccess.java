package com.cargosetu.claims;

import java.util.List;

/** Test access to the pack's PDF helpers. */
public final class ClaimPackServiceAccess {
    private ClaimPackServiceAccess() {
    }

    public static byte[] merge(List<byte[]> pdfs) throws Exception {
        return ClaimPackService.merge(pdfs);
    }

    public static int pages(byte[] pdf) throws Exception {
        return ClaimPackService.pageCount(pdf);
    }
}
