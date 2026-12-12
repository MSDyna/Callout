# Callout session handoff — 2026-12-12

This records implementation state and next steps. It contains no credentials or private keys.

## User goal
Support Android and iPhone members in the same Callout team using the existing Google Apps Script + Google Sheets backend. Keep infrastructure at $0. Do not add billing or paid services.

## Existing project
- GitHub repository: https://github.com/QuietSignal256/Callout
- Default branch: main
- Android package: com.quietsignal.callout
- Firebase project: callout-b7e33
- Preserve the existing Apps Script /exec URL during rollout.
- Existing admin portal remains on GitHub Pages.

## Work completed
1. Added iPhone Progressive Web App under member/.
2. Added member/manifest.webmanifest for Home Screen installation.
3. Added member/service-worker.js for caching, notification click handling, and Firebase Messaging background notification handling.
4. Added Callout icon at member/callout-icon.svg.
5. Added firebase.json and .firebaserc to publish only the member/ directory to Firebase Hosting project callout-b7e33.
6. Updated google-apps-script/Code.gs:
   - Adds fcmPlatform member column.
   - Tags registered FCM tokens as web or android.
   - Sends web push payloads to web tokens and preserves Android-priority payloads for Android tokens.
   - Web push links to Firebase Hosting app URL.
7. Updated README with iPhone PWA details.
8. Added member/SETUP.md with setup, backend deployment, hosting deployment, and iPhone installation steps.

## PWA features implemented
- Existing one-time invitation codes and shared backend member records.
- Member ID and generated device token stored in browser localStorage.
- Availability toggle.
- Polls existing backend for callouts.
- Acknowledged, En Route, and On Scene responses.
- Team Leader callout creation, response roster, and callout closure.
- WARNO mission category.
- Firebase web-push registration UI and background messaging handler.

## IMPORTANT: Not live / not verified
The PWA code is committed, but configuration and deployment are not complete:

1. Register a Firebase Web App for project callout-b7e33 if one does not exist.
2. Add its public Firebase web config values (apiKey, messagingSenderId, appId) to member/index.html and member/service-worker.js.
3. Create or view the Web Push certificate public VAPID key in Firebase Console and add it to member/index.html.
4. Never put Firebase service-account private keys, Admin SDK private keys, or Apps Script ADMIN_KEY in browser files or GitHub.
5. Review latest google-apps-script/Code.gs, copy it into the existing Callout Backend Apps Script project, save, and run setupCallout() once if needed. It adds a column and is intended to preserve existing member/token data.
6. Deploy a new version of the existing Apps Script web app deployment. Preserve the existing /exec URL.
7. From repository root, install/use Firebase CLI and run:
   firebase login
   firebase deploy --only hosting
8. Verify hosting at https://callout-b7e33.web.app/.
9. Test invite claim, availability, callout creation, responses, leader roster, closure, and push on Android and an actual iPhone.

## iPhone install instructions
On iOS/iPadOS 16.4 or later:
1. Open https://callout-b7e33.web.app/ in Safari.
2. Share > Add to Home Screen.
3. Open Callout from the Home Screen icon.
4. Enter the one-time invitation code.
5. Tap Enable notifications and grant permission.

iPhone web push requires the installed Home Screen web app and user permission. Delivery can be affected by Focus/DND, network, iOS behavior, FCM, and backend quotas.

## WARNO behavior and limitations
- WARNO is listed as a mission category in the PWA.
- Acknowledgment is recorded by the shared backend.
- iPhone PWA currently instructs members to open Clock and create an alarm manually. iOS does not provide a reliable supported web API to launch Clock directly into the new-alarm composer.
- Android native app alarm-intent behavior is a separate native change and is not verified by this PWA work.

## Reliability and security cautions
- Prototype only, not a certified emergency dispatch system or sole emergency communications method.
- Existing Apps Script authentication uses bearer credentials and public endpoint access; this is not strong enterprise authentication.
- PWA member device token is currently held in localStorage; protect the device and sign out before handing it to another person.
- Do not put sensitive mission data in generic push payloads. Current web push text is generic and links into the app.
- A push send does not prove a member received or acknowledged it.
- Keep secrets, tokens, operational details, and private keys out of GitHub.
- Keep Firebase on Spark/free plan; do not enable billing.


## Shared member accounts and availability (new work)
Implemented in GitHub on 2026-12-12:
- Members now receive a unique 8-digit access number when an administrator creates their account.
- Android and iPhone PWA sign-in both use the officer's assigned name + 8-digit number.
- Each device gets its own generated device token; the new `Devices` sheet stores one row per device with its own FCM token and platform.
- Member availability remains on the single Members row and is therefore shared across devices.
- Existing Android device tokens and FCM token/platform values are migrated from Members into Devices by `setupCallout()`.
- Existing members are assigned access numbers by `setupCallout()` if they do not already have one.
- Admin portal shows a simple **System Status** list with only officer name and Available/Unavailable; refreshes automatically every 15 seconds.
- Admin roster displays the assigned access number; admin can reset the number without disconnecting already-signed-in devices.
- Android member screen shows a simple team availability list under System Status.
- Android and PWA sign-in code and Apps Script backend changes are committed; they are not deployed or runtime-tested yet.

Relevant commits:
- Backend shared accounts / device table: `1e1a6ef3cced9ccec4901992582cbaf9f1c95368`
- Backend member status response shape: `6a45791c5940bca726d8fd48459973304d789b8e`
- Admin status + member access number UI: `79305e6b307501a1dca433f4b85eea8770365053`, `0e6cc3a49a109b015ecd77dea6552db373732480`, `ed58e7c438d1ba294626b56a89f1de2adb448adf`
- iPhone PWA name/number sign-in: `7c8f75c8f0b9ec7dbeafa3868f8cd3166386ca36`
- Android name/number sign-in and status list: `4254d62dbbe270a608f2d0ac3a2425f41f553084`, `6d0f1d44473a738d7592cd16ab08e9c2cb5593a5`

Deployment order for these changes:
1. Back up the Google Sheet.
2. Copy latest `google-apps-script/Code.gs` into the existing Apps Script project.
3. Run `setupCallout()` once. This creates Devices, migrates existing device sessions/FCM tokens, and assigns missing access numbers. Verify member records and device rows before proceeding.
4. Deploy a new version of the existing Apps Script web app, keeping the same /exec URL.
5. Publish the updated Android app build for all users; old installed Android versions may continue to work with migrated device tokens, but new users need the updated build to sign in with name + number.
6. Deploy Firebase Hosting after Firebase Web config and VAPID values are populated.
7. Test a single test account on Android and iPhone: sign in on both, toggle availability on one, verify the other and System Status reflect it, then verify both device tokens receive callout pushes.

Security note: an 8-digit numeric access number is a PIN-like shared secret, not strong authentication. Keep it private, limit access to trusted members, and do not use sensitive mission data until the backend is hardened and tested.

## Next session priority
Resume with Firebase web app and VAPID configuration in member/SETUP.md. Deploy and test the updated Apps Script backend and Firebase Hosting. Then test with at least one Android and one iPhone.
