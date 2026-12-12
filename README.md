# Callout

A focused team callout and response workflow. The current public website is a local-browser prototype; an Android APK and shared backend are under development.

## Current web prototype

Open `index.html` in a modern browser. It uses local browser storage and fictional demo members.

## Planned zero-cost Android architecture

- Android APK built with Capacitor/native Android components.
- Google Sheets for shared member, callout, and response records.
- Google Apps Script web app as the free HTTPS API.
- Native Android WorkManager polling to generate local notifications.
- One-time invitation codes and device-based member sessions.
- No SMS, no paid Firebase/Supabase tier, and no required paid hosting.

## Development status

The repository contains a first Google Apps Script backend and Android notification polling components. The Android application shell, invitation screens, administrator interface, response synchronization, and APK build pipeline are not yet complete.

See:
- `docs/GOOGLE_SHEETS_BACKEND.md`
- `docs/ANDROID_NOTIFICATIONS.md`

## Prototype limitations

Google Sheets and Apps Script have quotas and execution limits. WorkManager polling is delayed/best-effort and is not instant push delivery. Do not use this prototype for emergency dispatch or sensitive operational information. It requires testing and review before any real-world operational use.

## Product scope

Callouts only. No chat, GPS tracking, attachments, or general communications.
