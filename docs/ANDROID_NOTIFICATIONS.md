# Android notification implementation

This folder contains the first native Android notification components for Callout.

## Behavior

- Uses Android WorkManager for a network-constrained periodic background check.
- Uses a 15-minute interval (Android's minimum periodic WorkManager interval).
- Reads active callouts from Firestore and checks whether the signed-in member ID is in `eligibleMemberIds`.
- Posts a high-importance local Android notification.
- Uses a stable notification ID so repeat checks do not create duplicate notifications.
- Keeps mission type and meeting address out of lock-screen notification text.
- Opens the Callout activity with the callout document ID when tapped.

## Required Android dependencies

Add compatible versions of these dependencies to the Android app module:

- `androidx.work:work-runtime-ktx`
- `androidx.core:core-ktx`
- `com.google.firebase:firebase-firestore`
- `com.google.android.gms:play-services-tasks`

The Android project must also apply the Google Services Gradle plugin and include the Firebase project's `google-services.json`.

## Integration

1. Copy the Kotlin files in this folder into the Android app's package directory:
   `app/src/main/java/com/quietsignal256/callout/notifications/`
2. Confirm the app's launcher activity is `com.quietsignal256.callout.MainActivity`, or update the import in `CalloutNotifier.kt`.
3. Call `CalloutNotifier.createChannel(this)` and `CalloutNotificationScheduler.schedule(this)` from the application startup path after Firebase is initialized.
4. After a member accepts an invitation, save their stable member ID in the shared preferences file `callout_notification_state` under key `member_id`.
5. Ensure Firestore documents follow the schema below.

## Firestore callout schema expected by this worker

Collection: `callouts`

Each document:
- `status`: string, `active` or `closed`
- `createdAt`: Firestore Timestamp
- `eligibleMemberIds`: array of stable member ID strings
- `missionType`: string
- `address`: string

The worker intentionally does not display `missionType` or `address` in the notification.

## Important limitations

This is a background polling fallback, not a server-pushed notification. WorkManager periodic jobs have a minimum 15-minute interval and Android controls the actual execution time. Battery saver, Doze, force-stop, missing network, notification permission, and OEM battery controls can delay or prevent alerts. A user force-stopping the app can prevent scheduled work until the app is opened again.

A high-importance local notification controls how Android presents an alert after the app detects it; it does not force the operating system or network to deliver the alert immediately. Sound and vibration are also subject to device settings and user permissions.

The worker is an integration starter, not a complete production system. The existing web prototype still stores data in browser localStorage; it must be migrated to Firestore before this worker can observe real callouts. Member authentication, invitation issuance, membership revocation, and response synchronization are separate integration tasks.
