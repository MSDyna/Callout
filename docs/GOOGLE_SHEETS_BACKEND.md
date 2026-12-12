# Callout Google Sheets backend (free prototype)

This replaces Firebase/Supabase with Google Sheets plus a Google Apps Script web app. No billing account or paid API is required.

## 1. Create the spreadsheet backend

1. Create a blank Google Sheet named **Callout Backend**.
2. Open **Extensions > Apps Script**.
3. Replace the editor's contents with `google-apps-script/Code.gs` from this repository.
4. Save the Apps Script project.
5. Select `setupCallout` and click Run. Approve the Google authorization prompt.
6. In Apps Script **Project Settings > Script Properties**, add:
   - Property: `ADMIN_KEY`
   - Value: a long random string you create and keep private.
7. Choose **Deploy > New deployment > Web app**.
8. Set **Execute as: Me** and **Who has access: Anyone**.
9. Deploy and copy the web app URL ending in `/exec`.

The public endpoint is required so the Android app can reach it without interactive Google sign-in. It uses a private admin key and per-device invitation credentials. These are bearer secrets, not strong authentication. Do not use sensitive operational information in this prototype.

## 2. What the script creates

- Members: member IDs, names, one-time invitation codes, device tokens, availability, active state.
- Callouts: mission type, address, creation time, status, eligible member IDs.
- Responses: callout ID, member ID, response, timestamp.

Apps Script actions:
- `adminCreateMember`
- `claimInvite`
- `adminSetAvailability`
- `adminCreateCallout`
- `adminCloseCallout`
- `adminList`
- `poll`
- `respond`

Admin actions require the `ADMIN_KEY` script property. The member app uses a one-time invitation code to claim a device and then polls with its member ID and device token.

## 3. Android integration

The Kotlin worker now polls the Apps Script URL and creates a local Android notification for each eligible callout not previously notified on that device.

After a member claims an invitation, save these values in private app preferences:
- `callout_api_url`: the deployed `/exec` URL
- `member_id`: returned by `claimInvite`
- `device_token`: the random device token created for that installation

Schedule WorkManager at a 15-minute periodic interval. Android may delay execution. This is not an instant or guaranteed push notification.

## 4. Free-tier and operational limits

Google Sheets and Apps Script have quotas and execution limits. This design is intended for a small-team prototype and modest callout volume. It is not a high-availability dispatch service. If quotas are exceeded, requests may fail until quotas reset.

The current repository still has a browser-only localStorage website and is not yet connected to this backend. The Android project shell, invitation UI, admin interface, response synchronization, and APK build workflow still need to be implemented.
