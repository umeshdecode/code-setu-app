package com.cargosetu.agreement;

/** Test access to the agreement fingerprint. */
public final class ServiceAgreementServiceHash {
    private ServiceAgreementServiceHash() {
    }

    public static String of(ServiceAgreement a) {
        return ServiceAgreementService.hash(a);
    }
}
