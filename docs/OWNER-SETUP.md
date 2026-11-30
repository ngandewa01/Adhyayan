# What the owner must create (nothing here is copied from the old app)

## 1. Signing key (new, never reuse the old one)
```
keytool -genkeypair -v -storetype PKCS12 -keystore adhyayan-release.p12 -alias adhyayan -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 adhyayan-release.p12      # paste the output into the secret below
```
Keep the .p12 and password somewhere safe outside Git. Losing it means you cannot update the Play app.

## 2. GitHub secrets (repo Settings > Secrets and variables > Actions)
| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_B64` | base64 of the .p12 above |
| `SIGNING_PASSWORD` | the keystore password (key password is the same) |
| `GOOGLE_SERVICES_JSON_B64` | optional until Phase 2: base64 of the new project's google-services.json |

Without the signing secrets the CI build stops with "SIGNING_KEYSTORE_B64 secret is missing". That is expected until you add them.

## 3. New Firebase project (Phase 2, before any cloud sync)
1. console.firebase.google.com > Add project (new, not the old one).
2. Add Android app, package `app.adhyayandesk` (change if the name check changes it). Add the SHA-1 and SHA-256 of the **new** release key (and of Play App Signing later).
3. Authentication > turn on Google sign-in. Firestore > create database (asia-south1).
4. Download google-services.json, base64 it into `GOOGLE_SERVICES_JSON_B64`. Never commit it (it is git-ignored).
5. Do NOT put AI keys in Remote Config. Each academy enters its own Groq/Gemini key in Settings.
6. Firestore rules: I will write them keyed by academy; you paste and publish them in the console.

## 4. Later
Play Console developer account (one-time fee), privacy policy URL, Data safety form, app signing enrolment.

## Heads-up about the OLD repo (not touched)
`vidhyadhan_academy` is **public** and has `android/app/google-services.json` committed, including its Firebase API key. Firebase keys are not secret by design, but you should restrict that key in Google Cloud Console (APIs & Services > Credentials > restrict to the Android app + SHA-1) and make sure Firestore rules are locked down.
