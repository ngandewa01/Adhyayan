# AdhyayanDesk (working name)

Android app for coaching academies and study rooms (Abhyasika): students and fees, seats and monthly dues, enquiries, reports, Telegram bot, AI helpers. Local-first (Room), optional Firebase sync.

Copied from a private source app and being turned into a product for many academies. See:

- [docs/CHANGE-LIST.md](docs/CHANGE-LIST.md): everything that must change before this can be sold
- [docs/OWNER-SETUP.md](docs/OWNER-SETUP.md): what the owner must create (Firebase, signing key, CI secrets)
- [docs/NAME-CHECK.md](docs/NAME-CHECK.md): name and package availability

Build: `cd android && ./gradlew assembleRelease` (CI does this on every push touching `android/`).
