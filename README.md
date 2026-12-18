# JARVIS AI

Android personal assistant, built online by GitHub Actions.

**Install:** open **Releases**, tap the newest `jarvis-N.apk`, download and open it. Updates install over the old one.
**AI brain:** follow `docs/SETUP.md`.

| Folder | What it does |
| --- | --- |
| `.github/workflows/build-apk.yml` | Tests, builds and publishes the signed APK |
| `backend/worker.js` | The Cloudflare proxy that holds the Claude key |
| `app/src/main/java/com/jarvis/ai/ui` | Screens |
| `.../brain` | Claude client, tool use, offline command parser |
| `.../voice` | Push to talk, wake word service, voice matching |
| `.../tools` | Calls, WhatsApp, alarms, reminders, contacts |
| `.../data` | Encrypted storage, settings |
