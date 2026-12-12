# Firebase push notifications setup

Callout now contains the Android Firebase Messaging receiver and Apps Script FCM HTTP v1 sender. Push is not active until the one-time Firebase configuration below is completed.

## Firebase project (free Spark plan)
1. Open Firebase Console and create a project for Callout. Stay on the no-cost Spark plan; do not add a billing account.
2. Add an Android app with package name `com.quietsignal.callout`.
3. Download `google-services.json` and place it at `app/google-services.json` in this repository. Do not edit the file.
4. Enable Firebase Cloud Messaging API (HTTP v1) for the Firebase project's Google Cloud project.
5. Record the Firebase project ID (not the display name).

## Android Gradle configuration
After `google-services.json` is in place, enable the Google Services Gradle plugin in the root and app Gradle files. The app dependency on Firebase Messaging and the manifest receiver are already present. The plugin version should be `4.4.2`; add `id("com.google.gms.google-services") version "4.4.2" apply false` to the root plugins block and `id("com.google.gms.google-services")` to the app plugins block.

## Apps Script configuration
1. In the existing Callout Backend Apps Script project, replace `Code.gs` with the repository's current `google-apps-script/Code.gs`.
2. In Project Settings, enable **Show appsscript.json manifest file in editor**. Replace the manifest with `google-apps-script/appsscript.json` from this repository.
3. In Script Properties, add `FIREBASE_PROJECT_ID` with the Firebase project ID. Keep the existing `ADMIN_KEY` unchanged and private.
4. Save, run a function once, and accept the new Firebase Messaging and external request authorization scopes.
5. In the Firebase project's Google Cloud IAM, ensure the Google account that owns/runs this Apps Script has permission to send Firebase Cloud Messaging messages (Firebase Cloud Messaging API Admin). Enable the Firebase Cloud Messaging API.
6. Deploy > Manage deployments > Edit > New version > Deploy. Keep the existing web app URL.

## Verification
- Install the newly built APK after `google-services.json` is added and the build succeeds.
- Register a member device; the app obtains an FCM token and registers it against that member's device credentials.
- Create a test callout with a test member marked available. Apps Script sends a high-priority FCM notification to registered eligible devices.
- Check the member app's Connection diagnostics for backend health, notification permission, and push-token registration.

## Important
- FCM is event-driven and is more appropriate than rapid background polling, but delivery is not guaranteed. Android notification permission, network availability, device power management, and vendor-specific battery controls still matter.
- Foreground pages continue to refresh every 15 seconds. WorkManager remains a fallback and may run later than its 15-minute minimum.
- Do not rely on this prototype for emergency dispatch until it has been thoroughly tested across the actual phones and network conditions.
- Never commit `google-services.json` to a public repository if it contains project configuration you prefer to keep private. Firebase client configuration is not an admin secret, but repository visibility should be considered. Never put the Apps Script `ADMIN_KEY` or a service-account private key in the APK or repository.