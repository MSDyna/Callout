# Callout

A focused team callout and response workflow for Android.

## Android app

The repository now includes an Android Studio Gradle project. It supports:
- Administrator access using the private Apps Script `ADMIN_KEY`.
- Creating member accounts with unique 8-digit access numbers.
- Signing in on Android and iPhone with the same officer name and access number.
- Multiple device sessions and push tokens per member account.
- Shared availability across signed-in devices.
- Creating and closing callouts.
- Member responses: Acknowledged, En Route, and On Scene.
- Background notification polling using Android WorkManager.

## Backend

- Google Sheets stores members, callouts, and responses.
- Google Apps Script provides the HTTPS API.
- The Android app endpoint is configured in `android-native/BackendConfig.kt`.
- Do not put the administrator key in source code or distribute it with the APK. It is entered in the administrator screen.

## Build

Open this repository in Android Studio and build the `app` module, or use the GitHub Actions workflow **Build Android APK**. The workflow produces a debug APK artifact for testing.

## Important limitations

This is an early prototype, not an emergency dispatch platform. WorkManager checks periodically (minimum interval 15 minutes) and Android may delay work further; notifications are not instant or guaranteed. Google Sheets and Apps Script have quotas and execution limits. The current backend uses bearer-style device tokens and an administrator key, not strong enterprise authentication. Test with non-sensitive data and a small group before any operational reliance.

The public website remains a local-browser prototype and is separate from the shared Android backend.

## Scope

Callouts only. No chat, GPS tracking, attachments, or general messaging.


## iPhone member web app (PWA)

The `member/` directory contains an installable iPhone Home Screen web app. It uses the same Apps Script member accounts, 8-digit access numbers, multi-device sessions, shared availability, roles, callouts, and responses as Android. Firebase Hosting is configured to publish only this directory, keeping source files and administration code out of the hosted member site.

See [member/SETUP.md](member/SETUP.md) for Firebase Web App/VAPID configuration, Apps Script deployment, Firebase Hosting deployment, and iPhone installation steps.

The iPhone web app supports web push on iOS/iPadOS 16.4 or later after the user adds it to the Home Screen and grants permission. Web push configuration is not complete until the Firebase Web App settings and public VAPID key are entered in the client and the updated Apps Script backend is deployed.
