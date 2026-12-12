# Continue with Google

`POST /auth/google {"idToken": "..."}` (public). `/auth/google/login` and `/auth/google/signup` do the same
for older app builds.

1. The app signs in with Google (`google_sign_in`, `serverClientId` = our **Web** client ID) and sends the ID token.
2. `GoogleAuthService` verifies signature, expiry, issuer, audience (`GOOGLE_CLIENT_IDS`) and `email_verified`.
3. Match: user with this `google_sub` → else user with the same email (linked now) → else a new
   company owner (`StaffService.createOwnerFromGoogle`: owner role, random password, no mobile).
4. Response: the usual `TokenResponse` + `nextStep`:
   - `ADD_MOBILE`: no usable mobile (new Google user, or a flagged duplicate). The app verifies one with
     `/api/v2/cargosetu/staff/myprofile/mobile/send-otp` + `/verify` (see otp-login.md).
   - `COMPANY_SETUP`: no company yet.
   - `HOME`.

Deleted/disabled users are refused. An email already linked to a different Google account is refused.

## One-time Google Cloud setup

1. [Google Cloud console](https://console.cloud.google.com/) → new project (e.g. CargoSetu).
2. APIs & Services → OAuth consent screen: External, app name, support email; while in Testing,
   add the Gmail addresses that may sign in as test users.
3. Credentials → Create OAuth client ID:
   - **Web application** (no redirect URIs needed). Its client ID is the app's `serverClientId`
     and must be in `GOOGLE_CLIENT_IDS`.
   - **Android**, package name = the app's applicationId (now `com.example.cargo_setu`), SHA-1 of the
     debug keystore (`keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`)
     and another Android client for the release keystore SHA-1. Changing the applicationId later means new
     Android clients.
4. Server env: `GOOGLE_CLIENT_IDS=<web client id>` (add other client IDs comma separated if a client sends
   tokens issued to them). Restart the backend.
