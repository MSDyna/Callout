# Android notification implementation

Callout now uses a free Google Apps Script / Google Sheets endpoint for the prototype rather than Firebase.

## Behavior

- WorkManager performs a network-constrained background poll every 15 minutes (Android's minimum periodic interval).
- The worker calls the deployed Apps Script `/exec` URL with the member ID and device token.
- The Apps Script endpoint returns active callouts for which that member is eligible.
- The worker posts a high-importance local Android notification for each callout it has not already notified about on that device.
- Notification text is generic; mission type and address are not exposed on the lock screen.
- Tapping the notification opens the app with the callout document ID.

## Required Android dependencies

- `androidx.work:work-runtime-ktx`
- `androidx.core:core-ktx`

No Firebase SDK is required for this implementation.

## Required manifest permissions

Add these to the Android manifest:

- `android.permission.INTERNET`
- `android.permission.POST_NOTIFICATIONS` (runtime permission must also be requested on Android 13+)

## Integration

1. Copy Kotlin files into `app/src/main/java/com/quietsignal256/callout/notifications/`.
2. Confirm `com.quietsignal256.callout.MainActivity` exists or update the import in `CalloutNotifier.kt`.
3. Call `CalloutNotifier.createChannel(this)` and `CalloutNotificationScheduler.schedule(this)` after app startup and after member registration.
4. Save the Apps Script `/exec` URL, member ID, and device token in private app preferences using the keys in `CalloutNotificationWorker.kt`.
5. Request notification permission before expecting alerts.

## Important limitations

This is periodic polling, not server-pushed delivery. WorkManager may run later than its 15-minute interval due to Doze, battery saver, OEM restrictions, missing connectivity, or Android scheduling. Force-stopping the app can prevent background work until the app is opened again. Sound and vibration depend on user/device settings.

The worker is a first integration component, not a completed APK. The Android project shell, invitation UI, admin interface, response UI, and complete app-to-Sheets synchronization still need implementation. See `docs/GOOGLE_SHEETS_BACKEND.md`.
