# Mobile OTP login and SMS

Company users (owners and staff) can log in with mobile number + OTP. Customers never log in.

## Endpoints

| Call | Who | Body | Result |
| --- | --- | --- | --- |
| `POST /auth/otp/send` | public | `mobileCountryCode`, `mobileNumber` | `{status, message, expiresInSeconds, resendAfterSeconds}` (+ `mockOtp` when `app.auth.otp.mock=true`) |
| `POST /auth/otp/verify` | public | + `otpCode` | `TokenResponse` (same as password login) |
| `POST /api/v2/cargosetu/staff/myprofile/mobile/send-otp` | signed in | `mobileCountryCode`, `mobileNumber` | as send; the number must be free |
| `POST /api/v2/cargosetu/staff/myprofile/mobile/verify` | signed in | + `otpCode` | profile; number saved, `mobileVerified=true`, `mobileNeedsUpdate=false` |

Errors come back as `{responseCode, responseMessage}` with a message meant for the user
(HTTP 400 like other validation errors; `responseCode` 429 limits, 503 daily cap, 502 SMS failure).

## Rules (`OtpProperties`, `app.auth.otp.*`)

| Rule | Default |
| --- | --- |
| Code | 6 digits, `SecureRandom` |
| Expiry | 5 minutes |
| Stored as | HMAC-SHA256(purpose:phone:code) with `OTP_SECRET` (falls back to `JWT_SECRET`) |
| Wrong tries per OTP | 5, then it stops working |
| Resend | after 60 s; max 3 per number per 15 min, 10 per day |
| Per IP | 20 sends per hour (in memory) |
| Lock | 10 wrong codes for a number in 24 h lock it for 60 min after the last wrong one |
| Single use | used, replaced by a new send, or killed by the cap / SMS failure |
| Purpose | `LOGIN` / `VERIFY_MOBILE`; a code for one never works for the other |

Old rows are deleted after 7 days (03:30 daily). Table `tblt_otp_challenge`.

## SMS providers (`app.sms.provider`)

| Value | Use |
| --- | --- |
| `log` (default) | Writes the SMS text to the server log/console. Local and first server tests. |
| `android_gateway` | Your Android phone's SIM via [SMS Gateway for Android](https://github.com/capcom6/android-sms-gateway). |
| `msg91` | Not built yet; needs DLT registration (sender id + OTP template). Add a `SmsProvider` bean. |

Every attempt is written to `tblt_sms_log`. For capped providers (`android_gateway`), sends stop at
`app.sms.daily-cap` (default 90, day in `Asia/Kolkata`), with a console warning at 80%.
Other notification SMS (staff created etc.) still go through the old notification stub and send nothing,
so they don't use the SIM quota.

### Set up the phone gateway (Cloud mode)

1. On the Android phone with the SIM, install **SMS Gateway for Android** (Play Store or the GitHub release APK).
2. Allow SMS permission, turn on **Cloud server**, tap **Start**. Note the username and password it shows.
3. Keep the app allowed to run in the background (battery optimisation off) and the phone online.
4. In the server `.env` (or service environment):
   ```
   SMS_PROVIDER=android_gateway
   SMS_GATEWAY_USERNAME=<from the app>
   SMS_GATEWAY_PASSWORD=<from the app>
   SMS_DAILY_CAP=90        # your plan's daily SMS limit minus a margin
   OTP_SECRET=<any long random string>
   ```
5. Restart the backend. The console shows `SMS provider: android_gateway (daily cap 90)`.

Local mode instead: `SMS_GATEWAY_URL=http://<phone-ip>:8080/message` with the app's Local server
credentials; the backend and phone must be on the same network.

### Testing without spending SMS

`OTP_TEST_NUMBERS=+919999999999` and `OTP_TEST_CODE=123456` make those numbers accept the fixed
code with no SMS. Leave them empty for real users.
