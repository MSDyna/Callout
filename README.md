# Callout

A focused team callout and response workflow for Android.

## Android app

The repository now includes an Android Studio Gradle project. It supports:
- Administrator access using the private Apps Script `ADMIN_KEY`.
- Creating members and one-time invitation codes.
- Marking members available or unavailable.
- Creating and closing callouts.
- Member device registration with a one-time invitation.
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
