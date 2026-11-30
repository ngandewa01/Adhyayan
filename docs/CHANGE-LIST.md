# Everything that must change (from audit + copy)

Done in Phase 0 (this commit)
- [x] Fresh copy of `android/` only, no history. Excluded: google-services.json, keystores, local.properties.
- [x] Package/namespace/applicationId `in.vidyadhan.academy` -> `app.adhyayandesk` (dirs, imports, Room schema folder). Provisional until name check is confirmed.
- [x] versionCode 1 / versionName 0.1.0; signing alias default `adhyayan`; app label and theme renamed.
- [x] CI workflow: AdhyayanDesk artifact names, optional GOOGLE_SERVICES_JSON_B64, own signing secrets.
- [x] .gitignore blocks google-services.json, .p12, .pfx, .jks, .keystore.

Not copied on purpose: the Next.js website/portal prototype (root `src/`, `firebase/`, `docs/`). It is a demo with seed data and Vercel settings; say if you want it as a separate product.

## Phase 1: de-brand
Remaining hard-coded owner branding (14 files):
- `AppSettings.kt:45` default academy name "Vidyadhan Academy" -> blank until setup wizard
- `ui/Theme.kt`, `MainActivity.kt`: `VidyadhanTheme` -> `AppTheme`; colours/logo from Brand config
- `lock/LockScreen.kt:104`, `Templates.kt:46`, `settings/SettingsTab.kt:514`, `students/StudentsUi.kt:744,991`: Marathi literal "विद्याधन अकॅडमी" -> `Brand.name`
- `home/Broadcast.kt:79-89`: template messages sign off "Vidyadhan Academy" and mention "MPSC batch" -> use `{academy}` and `{exam}`
- `telegram/BotPage.kt:73`: example bot name
- `settings/SettingsTab.kt:692`: backup file name `vidyadhan-backup-*.zip`
- `ai/Groq.kt:57`: system prompt names the academy
- Tests (TabsTest, ScreenshotTest, ApiKeysTapTest) use the old theme/name
- Owner's logo and launcher icon are still in `res/drawable/logo.png` and `res/mipmap-xxxhdpi/ic_launcher.png`: replace with neutral product art; per-academy logo is chosen at runtime.
- Currency and ₹ (62 uses), "receipt prefix" and labels -> one `Brand`/`AcademyConfig` object.

MPSC-specific (17 files): `ai/News.kt`, `NewsUi.kt`, `Groq.kt` (current-affairs checklist), `Gpt/Claude/Gemini/AiRouter.kt`, `khata/KhataUi.kt`, `Khata.kt`, `OldBook.kt`, `ui/Receipt.kt`, `Templates.kt`, `BotPage.kt`, `SettingsTab.kt`, `data/Entities.kt`, `home/Broadcast.kt`, `AppSettings.kt`. Exam name, subjects and checklist become per-academy settings; news feeds (`ai/Feeds.kt`: PIB, The Hindu, Indian Express) stay as defaults but editable.

## Shared AI keys
- `ai/RemoteKey.kt` + call in `AcademyApp.kt:19` + `groqFromFirebase/geminiFromFirebase` flags in AppSettings: **delete**. Keys come only from Settings (`ApiKeysUi.kt` already supports typing them).
- Remote Config dependency can then be dropped from Gradle.

## Sensitive data
Aadhaar number/photo appear in 10 files (AdmissionForm, Components, LibraryTab, SettingsTab, Entities, Fees, StudentsUi, LinkedDetails, Plan, Admission). Make off by default behind an academy setting; if enabled, show a consent note; exclude from cloud sync unless the academy opts in; encrypt at rest or drop photo capture. Needed for DPDP Act and the Play Data safety form.

## Cloud / multi-tenant (Phase 2, before hosting any customer data)
- `cloud/Cloud.kt` syncs to `academies/{uid}`: one Google sign-in = one academy. Good base; needs academy-keyed Firestore rules, staff roles, and an export/delete-my-data path.
- Update flow: `update/Updater.kt` + `REQUEST_INSTALL_PACKAGES` permission are for side-loading from the owner's link (default URL is already empty). For Play: remove the permission and the in-app updater (Play rejects it); use Play in-app updates.
- Second Android permissions review: INTERNET, USE_BIOMETRIC, POST_NOTIFICATIONS only after that.

## Phase 2: setup wizard + languages
First launch: academy name, logo, colours, exam, language (Marathi/English/Hindi), currency, optional Telegram bot token, optional AI key. Strings: UI is English with Marathi templates; Hindi is new. Move literals to `strings.xml` (`values-mr`, `values-hi`) screen by screen.

## Phase 3-4
Pilot with 2-3 academies; Play Store listing, billing (Play subscription or invoice + licence key), privacy policy, Data safety form, third-party notices (`android/THIRD_PARTY_NOTICES.md` is copied; check fonts Inter/Jakarta/Mukta licences).
