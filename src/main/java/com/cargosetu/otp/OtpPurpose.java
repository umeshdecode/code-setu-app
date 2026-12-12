package com.cargosetu.otp;

/** What an OTP may be used for; a code for one purpose never works for another. */
public enum OtpPurpose {
    /** Log in with a registered mobile number. */
    LOGIN,
    /** A signed-in user proves a new or unverified mobile number. */
    VERIFY_MOBILE
}
