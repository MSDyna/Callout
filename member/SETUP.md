# Callout iPhone web app setup

The iPhone member app is a Progressive Web App hosted on Firebase Hosting. It shares the existing Apps Script API, member accounts, access numbers, availability, roles, callouts, and responses with Android.

## 1. Configure Firebase Web Push (one-time)

1. Open Firebase Console for project `callout-b7e33`.
2. Open Project settings and add a **Web app** if one does not already exist.
3. Copy the web app configuration values: `apiKey`, `messagingSenderId`, and `appId` (the project ID is already set to `callout-b7e33`).
4. In Project settings > Cloud Messaging, create or view the **Web Push certificates** key pair and copy the public VAPID key.
5. In `member/index.html`, replace the three `REPLACE_WITH_...` values in `FIREBASE_CONFIG` and replace `REPLACE_WITH_FIREBASE_WEB_PUSH_CERTIFICATE_KEY` in `VAPID_KEY`.
6. In `member/service-worker.js`, replace the matching three Firebase config placeholders with the same values.
7. These web configuration values and the VAPID public key are intended for client use. Never put a service-account private key, Firebase Admin private key, or the Apps Script ADMIN_KEY in these files.

## 2. Deploy the updated Apps Script backend

1. Open the existing **Callout Backend** Apps Script project.
2. Replace `Code.gs` with the current `google-apps-script/Code.gs` from this repository.
3. Save and run `setupCallout()` once. It creates the `Devices` sheet, migrates existing Android device tokens, and assigns an 8-digit access number to existing members without deleting their records.
4. Deploy > Manage deployments > Edit the existing web app deployment, select a new version, and deploy.
5. Keep the existing deployment URL unchanged. The Android app and web app use it.

Each officer has one account identified by their name and unique 8-digit access number. They can sign in on Android, iPhone, or both. The `Devices` sheet stores each device session and push token separately, while availability stays on the member record and is shared across devices. Android tokens continue to receive Android-priority messages; web tokens receive a visible web notification with a link to the iPhone app.

## 3. Deploy the web app to Firebase Hosting

The repository includes `firebase.json` and `.firebaserc`, configured to publish only the `member/` directory. This keeps source code, Apps Script code, documentation, and the admin portal out of the hosted site.

Install the Firebase CLI if needed, sign in, then run from the repository root:

```bash
firebase login
firebase deploy --only hosting
```

The expected hosting URL is:

`https://callout-b7e33.web.app/`

No Apple Developer membership is required for an iPhone Home Screen web app or its web push notifications.

## 4. Install on iPhone

1. Open `https://callout-b7e33.web.app/` in Safari on iPhone (iOS/iPadOS 16.4 or later for web push).
2. Tap Share > Add to Home Screen.
3. Open Callout from the new Home Screen icon.
4. Sign in using the officer's assigned name and 8-digit access number.
5. Tap **Enable notifications** and allow the permission prompt.

Push permission can only be requested from the installed Home Screen web app on iPhone. The web app must be opened at least once after installation.

## Current scope and limitations

- Member name/access-number sign-in, shared availability, polling, responses, Team Leader callout creation, response roster, and callout closure use the same backend as Android.
- Push is sent through Firebase Cloud Messaging; iPhone delivery uses Apple's Web Push service behind the scenes.
- WARNO acknowledgment is recorded, but iPhone does not provide a supported web API to create a Clock alarm or deep-link directly to the new-alarm composer. The app prompts the member to open Clock and create the alarm manually.
- Browser storage holds the member's device token. Treat the phone as a trusted device and sign out before handing it to someone else.
- This is still a prototype and not a sole emergency communications method. Push delivery, network access, Apps Script quotas, iOS Focus settings, and user notification permissions can affect delivery.
