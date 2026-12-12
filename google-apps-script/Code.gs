/**
 * Callout free Google Sheets backend.
 *
 * Setup:
 * 1. Create a blank Google Sheet.
 * 2. Extensions > Apps Script; replace Code.gs with this file.
 * 3. Run setupCallout() once and authorize.
 * 4. Project Settings > Script Properties: add ADMIN_KEY with a long random value.
 * 5. Deploy > New deployment > Web app; Execute as Me; access Anyone.
 * 6. Copy the deployment URL into the Android app configuration.
 *
 * This is a $0 prototype backend. The web app endpoint is public, so the
 * ADMIN_KEY and per-device tokens are bearer secrets, not strong identity.
 */

const TAB_MEMBERS = 'Members';
const TAB_CALLOUTS = 'Callouts';
const TAB_RESPONSES = 'Responses';

function setupCallout() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  ensureSheet_(ss, TAB_MEMBERS, ['memberId', 'name', 'inviteCode', 'deviceToken', 'available', 'active']);
  ensureColumn_(sheet_(TAB_MEMBERS), 'fcmToken');
  ensureColumn_(sheet_(TAB_MEMBERS), 'fcmPlatform');
  ensureColumn_(sheet_(TAB_MEMBERS), 'role');
  ensureSheet_(ss, TAB_CALLOUTS, ['calloutId', 'missionType', 'address', 'createdAt', 'status', 'eligibleMemberIds']);
  ensureColumn_(sheet_(TAB_CALLOUTS), 'notes');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'referenceNumber');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'senderName');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'senderMemberId');
  ensureSheet_(ss, TAB_RESPONSES, ['calloutId', 'memberId', 'status', 'updatedAt']);
  return 'Callout sheets are ready.';
}

function doGet(e) {
  return handle_(e && e.parameter ? e.parameter : {});
}

function doPost(e) {
  let body = {};
  try { body = JSON.parse(e.postData.contents || '{}'); } catch (_) {}
  return handle_(body);
}

function handle_(p) {
  try {
    const action = String(p.action || '');
    let result;

    switch (action) {
      case 'claimInvite':
        result = claimInvite_(p.inviteCode, p.deviceToken);
        break;
      case 'poll':
        result = poll_(p.memberId, p.deviceToken);
        break;
      case 'commandList':
        result = commandList_(p.memberId, p.deviceToken);
        break;
      case 'commandCreateCallout':
        result = commandCreateCallout_(p.memberId, p.deviceToken, p.missionType, p.address, p.notes);
        break;
      case 'commandCloseCallout':
        result = commandCloseCallout_(p.memberId, p.deviceToken, p.calloutId);
        break;
      case 'respond':
        result = respond_(p.memberId, p.deviceToken, p.calloutId, p.status);
        break;
      case 'memberSetAvailability':
        result = memberSetAvailability_(p.memberId, p.deviceToken, p.available);
        break;
      case 'registerFcmToken':
        result = registerFcmToken_(p.memberId, p.deviceToken, p.fcmToken, p.platform);
        break;
      case 'health':
        result = { status: 'ok', serverTime: new Date().toISOString() };
        break;
      case 'adminCreateMember':
        requireAdmin_(p.adminKey);
        result = adminCreateMember_(p.name, p.role);
        break;
      case 'adminSetAvailability':
        requireAdmin_(p.adminKey);
        result = adminSetAvailability_(p.memberId, p.available);
        break;
      case 'adminSetRole':
        requireAdmin_(p.adminKey);
        result = adminSetRole_(p.memberId, p.role);
        break;
      case 'adminSetActive':
        requireAdmin_(p.adminKey);
        result = adminSetActive_(p.memberId, p.active);
        break;
      case 'adminReissueInvite':
        requireAdmin_(p.adminKey);
        result = adminReissueInvite_(p.memberId);
        break;
      case 'adminCreateCallout':
        requireAdmin_(p.adminKey);
        result = adminCreateCallout_(p.missionType, p.address);
        break;
      case 'adminCloseCallout':
        requireAdmin_(p.adminKey);
        result = adminCloseCallout_(p.calloutId);
        break;
      case 'adminList':
        requireAdmin_(p.adminKey);
        result = adminList_();
        break;
      default:
        throw new Error('Unknown action');
    }

    return json_({ ok: true, data: result });
  } catch (err) {
    return json_({ ok: false, error: String(err.message || err) });
  }
}

function claimInvite_(inviteCode, deviceToken) {
  if (!inviteCode || !deviceToken) throw new Error('Invitation code and device token required');
  const sheet = sheet_(TAB_MEMBERS);
  const rows = records_(sheet);
  const row = rows.find(r => String(r.inviteCode) === String(inviteCode) && String(r.active) !== 'false');
  if (!row) throw new Error('Invalid or already-used invitation');
  if (row.deviceToken) throw new Error('Invitation has already been claimed');
  const rowNumber = row._row;
  const headers = headers_(sheet);
  sheet.getRange(rowNumber, headers.indexOf('deviceToken') + 1).setValue(deviceToken);
  sheet.getRange(rowNumber, headers.indexOf('inviteCode') + 1).setValue('');
  return { memberId: row.memberId, name: row.name, role: row.role || 'member' };
}

function poll_(memberId, deviceToken) {
  const member = authenticatedMember_(memberId, deviceToken);
  if (String(member.active) === 'false' || String(member.available) === 'false') {
    return { callouts: [], available: false };
  }
  const responses = records_(sheet_(TAB_RESPONSES));
  const latestByCallout = {};
  responses.filter(r => String(r.memberId) === String(memberId)).forEach(r => latestByCallout[r.calloutId] = r.status);

  const callouts = records_(sheet_(TAB_CALLOUTS))
    .filter(c => c.status === 'active')
    .filter(c => parseJsonArray_(c.eligibleMemberIds).includes(String(memberId)))
    .map(c => ({
      calloutId: c.calloutId,
      referenceNumber: c.referenceNumber || '',
      missionType: c.missionType,
      address: c.address,
      notes: c.notes || '',
      senderName: c.senderName || '',
      createdAt: c.createdAt,
      response: latestByCallout[c.calloutId] || 'Pending'
    }));
  return { callouts: callouts, available: String(member.available) !== 'false' };
}

function respond_(memberId, deviceToken, calloutId, status) {
  authenticatedMember_(memberId, deviceToken);
  const allowed = ['Acknowledged', 'En Route', 'On Scene'];
  if (!allowed.includes(status)) throw new Error('Invalid response');
  const callout = records_(sheet_(TAB_CALLOUTS)).find(c => String(c.calloutId) === String(calloutId) && c.status === 'active');
  if (!callout || !parseJsonArray_(callout.eligibleMemberIds).includes(String(memberId))) {
    throw new Error('Callout is not active or member is not eligible');
  }
  const sheet = sheet_(TAB_RESPONSES);
  sheet.appendRow([calloutId, memberId, status, new Date()]);
  return { status: status, updatedAt: new Date().toISOString() };
}

function adminCreateMember_(name, role) {
  if (!name) throw new Error('Member name required');
  const memberId = Utilities.getUuid();
  const inviteCode = randomCode_();
  const sh = sheet_(TAB_MEMBERS);
  const values = {
    memberId: memberId, name: String(name).trim(), inviteCode: inviteCode,
    deviceToken: '', available: true, active: true, fcmToken: '',
    role: role === 'leader' ? 'leader' : 'member'
  };
  ['memberId','name','inviteCode','deviceToken','available','active','role'].forEach(key => {
    if (headers_(sh).indexOf(key) < 0) ensureColumn_(sh, key);
  });
  const h = headers_(sh);
  const row = new Array(h.length).fill('');
  Object.keys(values).forEach(key => {
    const index = h.indexOf(key);
    if (index >= 0) row[index] = values[key];
  });
  sh.appendRow(row);
  return { memberId: memberId, name: String(name).trim(), inviteCode: inviteCode, role: values.role };
}
function registerFcmToken_(memberId, deviceToken, fcmToken, platform) {
  if (!fcmToken) throw new Error('FCM token required');
  const member = authenticatedMember_(memberId, deviceToken);
  const sh = sheet_(TAB_MEMBERS);
  const tokenCol = ensureColumn_(sh, 'fcmToken');
  const platformCol = ensureColumn_(sh, 'fcmPlatform');
  const normalizedPlatform = String(platform || 'android').toLowerCase() === 'web' ? 'web' : 'android';
  sh.getRange(member._row, tokenCol).setValue(String(fcmToken));
  sh.getRange(member._row, platformCol).setValue(normalizedPlatform);
  return { registered: true, platform: normalizedPlatform };
}

function sendCalloutPushes_(members, calloutId) {
  const projectId = PropertiesService.getScriptProperties().getProperty('FIREBASE_PROJECT_ID');
  if (!projectId) return { sent: 0, failed: 0, configured: false };
  const tokenMembers = members.filter(m => m.fcmToken);
  if (!tokenMembers.length) return { sent: 0, failed: 0, configured: true };
  let sent = 0, failed = 0;
  const oauth = ScriptApp.getOAuthToken();
  const endpoint = 'https://fcm.googleapis.com/v1/projects/' + encodeURIComponent(projectId) + '/messages:send';
  tokenMembers.forEach(member => {
    try {
      const message = {
        token: String(member.fcmToken),
        data: { calloutId: String(calloutId), event: 'new_callout' }
      };
      if (String(member.fcmPlatform || 'android') === 'web') {
        message.webpush = {
          notification: {
            title: 'New team callout',
            body: 'Open Callout to review and respond.',
            icon: 'https://quietsignal256.github.io/Callout/callout-icon.svg',
            badge: 'https://quietsignal256.github.io/Callout/callout-icon.svg'
          },
          fcmOptions: {
            link: 'https://quietsignal256.github.io/Callout/member/'
          }
        };
      } else {
        message.android = { priority: 'HIGH' };
      }
      const response = UrlFetchApp.fetch(endpoint, {
        method: 'post', contentType: 'application/json', muteHttpExceptions: true,
        headers: { Authorization: 'Bearer ' + oauth },
        payload: JSON.stringify({ message: message })
      });
      if (response.getResponseCode() >= 200 && response.getResponseCode() < 300) sent++; else failed++;
    } catch (err) { failed++; }
  });
  return { sent: sent, failed: failed, configured: true };
}

function memberSetAvailability_(memberId, deviceToken, available) {
  const member = authenticatedMember_(memberId, deviceToken);
  const value = String(available) === 'true' || available === true;
  const sheet = sheet_(TAB_MEMBERS);
  const headers = headers_(sheet);
  sheet.getRange(member._row, headers.indexOf('available') + 1).setValue(value);
  return { memberId: memberId, available: value };
}

function adminSetAvailability_(memberId, available) {
  const sheet = sheet_(TAB_MEMBERS);
  const row = records_(sheet).find(r => String(r.memberId) === String(memberId));
  if (!row) throw new Error('Member not found');
  const headers = headers_(sheet);
  sheet.getRange(row._row, headers.indexOf('available') + 1).setValue(String(available) === 'true' || available === true);
  return { memberId: memberId, available: Boolean(available) };
}

function adminCreateCallout_(missionType, address, notes, senderName, senderMemberId) {
  if (!missionType || !address) throw new Error('Mission type and meeting address are required');
  const members = records_(sheet_(TAB_MEMBERS))
    .filter(m => String(m.active) !== 'false' && String(m.available) !== 'false' && m.deviceToken);
  const eligible = members.map(m => String(m.memberId));
  if (!eligible.length) throw new Error('No registered, available members');
  const calloutId = Utilities.getUuid();
  const createdAt = new Date();
  const calloutSheet = sheet_(TAB_CALLOUTS);
  const refCol = ensureColumn_(calloutSheet, 'referenceNumber');
  const senderCol = ensureColumn_(calloutSheet, 'senderName');
  const senderIdCol = ensureColumn_(calloutSheet, 'senderMemberId');
  const notesCol = ensureColumn_(calloutSheet, 'notes');
  const datePrefix = Utilities.formatDate(createdAt, Session.getScriptTimeZone(), 'yyyy/MM/dd');
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  let sequence = 1;
  const priorRefs = records_(calloutSheet).map(c => String(c.referenceNumber || '')).filter(ref => ref === datePrefix || ref.indexOf(datePrefix + '-') === 0);
  priorRefs.forEach(ref => {
    if (ref === datePrefix) sequence = Math.max(sequence, 2);
    else {
      const suffix = Number(ref.substring(datePrefix.length + 1));
      if (Number.isFinite(suffix)) sequence = Math.max(sequence, suffix + 1);
    }
  });
  const referenceNumber = datePrefix + '-' + sequence;
  const h = headers_(calloutSheet);
  const calloutRow = new Array(h.length).fill('');
  const values = {calloutId:calloutId, missionType:missionType, address:address, createdAt:createdAt, status:'active', eligibleMemberIds:JSON.stringify(eligible), notes:String(notes || '').trim(), referenceNumber:referenceNumber, senderName:String(senderName || 'Unknown').trim(), senderMemberId:String(senderMemberId || '')};
  Object.keys(values).forEach(k => { const i=h.indexOf(k); if(i>=0) calloutRow[i]=values[k]; });
  try {
    calloutSheet.appendRow(calloutRow);
  } finally {
    lock.releaseLock();
  }
  const pushResult = sendCalloutPushes_(members, calloutId);
  return { calloutId: calloutId, referenceNumber: referenceNumber, eligibleCount: eligible.length, pushSent: pushResult.sent, pushFailed: pushResult.failed, pushConfigured: pushResult.configured, createdAt: createdAt.toISOString() };
}

function adminCloseCallout_(calloutId) {
  const sheet = sheet_(TAB_CALLOUTS);
  const row = records_(sheet).find(c => String(c.calloutId) === String(calloutId));
  if (!row) throw new Error('Callout not found');
  const headers = headers_(sheet);
  sheet.getRange(row._row, headers.indexOf('status') + 1).setValue('closed');
  return { calloutId: calloutId, status: 'closed' };
}

function adminList_() {
  return {
    members: records_(sheet_(TAB_MEMBERS)).map(m => ({
      memberId: m.memberId, name: m.name, available: m.available,
      registered: Boolean(m.deviceToken), active: m.active, role: m.role || 'member', invitePending: Boolean(m.inviteCode)
    })),
    callouts: records_(sheet_(TAB_CALLOUTS)),
    responses: records_(sheet_(TAB_RESPONSES))
  };
}


function adminSetRole_(memberId, role) {
  const value = role === 'leader' ? 'leader' : 'member';
  const sh = sheet_(TAB_MEMBERS), row = records_(sh).find(r => String(r.memberId) === String(memberId));
  if (!row) throw new Error('Member not found');
  sh.getRange(row._row, ensureColumn_(sh, 'role')).setValue(value);
  return { memberId: memberId, role: value };
}
function adminSetActive_(memberId, active) {
  const sh = sheet_(TAB_MEMBERS), row = records_(sh).find(r => String(r.memberId) === String(memberId));
  if (!row) throw new Error('Member not found');
  const value = String(active) === 'true' || active === true;
  sh.getRange(row._row, headers_(sh).indexOf('active') + 1).setValue(value);
  if (!value) sh.getRange(row._row, headers_(sh).indexOf('deviceToken') + 1).setValue('');
  return { memberId: memberId, active: value };
}
function adminReissueInvite_(memberId) {
  const sh = sheet_(TAB_MEMBERS), row = records_(sh).find(r => String(r.memberId) === String(memberId));
  if (!row) throw new Error('Member not found');
  const code = randomCode_(), h = headers_(sh);
  sh.getRange(row._row, h.indexOf('inviteCode') + 1).setValue(code);
  sh.getRange(row._row, h.indexOf('deviceToken') + 1).setValue('');
  sh.getRange(row._row, h.indexOf('active') + 1).setValue(true);
  return { memberId: memberId, inviteCode: code };
}
function requireLeader_(member) {
  if (String(member.role || 'member') !== 'leader') throw new Error('Command access is restricted to Team Leaders');
}
function commandList_(memberId, deviceToken) {
  const member = authenticatedMember_(memberId, deviceToken); requireLeader_(member);
  return adminList_();
}
function commandCreateCallout_(memberId, deviceToken, missionType, address, notes) {
  const member = authenticatedMember_(memberId, deviceToken); requireLeader_(member);
  return adminCreateCallout_(missionType, address, notes, member.name, memberId);
}
function commandCloseCallout_(memberId, deviceToken, calloutId) {
  const member = authenticatedMember_(memberId, deviceToken); requireLeader_(member);
  return adminCloseCallout_(calloutId);
}

function authenticatedMember_(memberId, deviceToken) {
  if (!memberId || !deviceToken) throw new Error('Member credentials required');
  const member = records_(sheet_(TAB_MEMBERS)).find(m => String(m.memberId) === String(memberId));
  if (!member || String(member.deviceToken) !== String(deviceToken) || String(member.active) === 'false') {
    throw new Error('Member device is not authorized');
  }
  return member;
}

function requireAdmin_(provided) {
  const expected = PropertiesService.getScriptProperties().getProperty('ADMIN_KEY');
  if (!expected || String(provided || '') !== expected) throw new Error('Admin authorization failed');
}

function ensureColumn_(sh, name) {
  const cols = headers_(sh);
  const existing = cols.indexOf(name);
  if (existing >= 0) return existing + 1;
  const next = Math.max(1, sh.getLastColumn() + 1);
  sh.getRange(1, next).setValue(name);
  return next;
}
function ensureSheet_(ss, name, columns) {
  let sh = ss.getSheetByName(name);
  if (!sh) sh = ss.insertSheet(name);
  if (sh.getLastRow() === 0) sh.appendRow(columns);
  return sh;
}
function sheet_(name) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sh = ss && ss.getSheetByName(name);
  if (!sh) throw new Error('Run setupCallout() first');
  return sh;
}
function headers_(sh) {
  return sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
}
function records_(sh) {
  if (sh.getLastRow() < 2) return [];
  const headers = headers_(sh);
  return sh.getRange(2, 1, sh.getLastRow() - 1, headers.length).getValues().map((values, i) => {
    const obj = { _row: i + 2 };
    headers.forEach((h, j) => obj[h] = values[j]);
    return obj;
  });
}
function parseJsonArray_(value) {
  try { return JSON.parse(String(value || '[]')).map(String); } catch (_) { return []; }
}
function randomCode_() {
  return Utilities.getUuid().replace(/-/g, '').substring(0, 10).toUpperCase();
}
function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
