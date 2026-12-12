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
const TAB_DEVICES = 'Devices';
const TAB_WARNO_REMINDERS = 'WarnoReminders';

function setupCallout() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  ensureSheet_(ss, TAB_MEMBERS, ['memberId', 'name', 'inviteCode', 'deviceToken', 'available', 'active']);
  ensureColumn_(sheet_(TAB_MEMBERS), 'fcmToken');
  ensureColumn_(sheet_(TAB_MEMBERS), 'fcmPlatform');
  ensureColumn_(sheet_(TAB_MEMBERS), 'role');
  ensureColumn_(sheet_(TAB_MEMBERS), 'accessNumber');
  ensureSheet_(ss, TAB_DEVICES, ['memberId', 'deviceToken', 'fcmToken', 'platform', 'lastSeen']);
  migrateLegacyDevices_();
  assignMissingAccessNumbers_();
  ensureSheet_(ss, TAB_CALLOUTS, ['calloutId', 'missionType', 'address', 'createdAt', 'status', 'eligibleMemberIds']);
  ensureColumn_(sheet_(TAB_CALLOUTS), 'notes');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'referenceNumber');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'senderName');
  ensureColumn_(sheet_(TAB_CALLOUTS), 'senderMemberId');
  ensureSheet_(ss, TAB_RESPONSES, ['calloutId', 'memberId', 'status', 'updatedAt']);
  ensureSheet_(ss, TAB_WARNO_REMINDERS, ['reminderId', 'memberId', 'deviceToken', 'calloutId', 'scheduledAt', 'triggerUid', 'status', 'createdAt']);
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
      case 'memberSignIn':
        result = memberSignIn_(p.name, p.accessNumber, p.deviceToken);
        break;
      case 'memberStatusList':
        result = memberStatusList_(p.memberId, p.deviceToken);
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
      case 'scheduleWarnoReminder':
        result = scheduleWarnoReminder_(p.memberId, p.deviceToken, p.calloutId, p.scheduledAt);
        break;
      case 'cancelWarnoReminder':
        result = cancelWarnoReminder_(p.memberId, p.deviceToken, p.calloutId);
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

function memberSignIn_(name, accessNumber, deviceToken) {
  const cleanName = String(name || '').trim().toLowerCase();
  const cleanNumber = String(accessNumber || '').replace(/\D/g, '');
  if (!cleanName || !/^\d{8}$/.test(cleanNumber) || !deviceToken) throw new Error('Enter your name and 8-digit access number');
  const member = records_(sheet_(TAB_MEMBERS)).find(m => String(m.name || '').trim().toLowerCase() === cleanName && String(m.accessNumber || '') === cleanNumber && String(m.active) !== 'false');
  if (!member) throw new Error('Name or access number is incorrect');
  const devices = sheet_(TAB_DEVICES);
  const existing = records_(devices).find(d => String(d.deviceToken) === String(deviceToken));
  if (existing) {
    devices.getRange(existing._row, headers_(devices).indexOf('memberId') + 1).setValue(member.memberId);
    devices.getRange(existing._row, headers_(devices).indexOf('lastSeen') + 1).setValue(new Date());
  } else devices.appendRow([member.memberId, String(deviceToken), '', 'android', new Date()]);
  return { memberId: member.memberId, name: member.name, role: member.role || 'member', available: String(member.available) !== 'false' };
}
function memberStatusList_(memberId, deviceToken) {
  authenticatedMember_(memberId, deviceToken);
  return { members: records_(sheet_(TAB_MEMBERS)).filter(m => String(m.active) !== 'false').map(m => ({name:String(m.name || ''),available:String(m.available) !== 'false'})) };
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
  const accessNumber = generateAccessNumber_();
  const sh = sheet_(TAB_MEMBERS);
  const values = {
    memberId: memberId, name: String(name).trim(), inviteCode: '', accessNumber: accessNumber,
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
  return { memberId: memberId, name: String(name).trim(), accessNumber: accessNumber, role: values.role };
}
function registerFcmToken_(memberId, deviceToken, fcmToken, platform) {
  if (!fcmToken) throw new Error('FCM token required');
  const member = authenticatedMember_(memberId, deviceToken);
  const sh = sheet_(TAB_DEVICES);
  const device = records_(sh).find(d => String(d.deviceToken) === String(deviceToken));
  if (!device) throw new Error('Device session not found');
  const h = headers_(sh);
  const normalizedPlatform = String(platform || 'android').toLowerCase() === 'web' ? 'web' : 'android';
  sh.getRange(device._row, h.indexOf('fcmToken') + 1).setValue(String(fcmToken));
  sh.getRange(device._row, h.indexOf('platform') + 1).setValue(normalizedPlatform);
  sh.getRange(device._row, h.indexOf('lastSeen') + 1).setValue(new Date());
  return { registered: true, platform: normalizedPlatform };
}

function sendCalloutPushes_(members, calloutId) {
  const projectId = PropertiesService.getScriptProperties().getProperty('FIREBASE_PROJECT_ID');
  if (!projectId) return { sent: 0, failed: 0, configured: false };
  const memberIds = members.map(m => String(m.memberId));
  const tokenMembers = records_(sheet_(TAB_DEVICES)).filter(d => memberIds.includes(String(d.memberId)) && d.fcmToken);
  if (!tokenMembers.length) return { sent: 0, failed: 0, configured: true };
  let sent = 0, failed = 0;
  const oauth = ScriptApp.getOAuthToken();
  const endpoint = 'https://fcm.googleapis.com/v1/projects/' + encodeURIComponent(projectId) + '/messages:send';
  tokenMembers.forEach(device => {
    try {
      const message = {
        token: String(device.fcmToken),
        notification: {
          title: 'New team callout',
          body: 'Open Callout to review and respond.'
        },
        data: { calloutId: String(calloutId), event: 'new_callout' }
      };
      if (String(device.platform || 'android') === 'web') {
        message.webpush = {
          notification: {
            title: 'New team callout',
            body: 'Open Callout to review and respond.',
            icon: 'https://quietsignal256.github.io/Callout/member/callout-icon.svg',
            badge: 'https://quietsignal256.github.io/Callout/member/callout-icon.svg'
          },
          headers: { TTL: '86400', Urgency: 'high' },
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


function scheduleWarnoReminder_(memberId, deviceToken, calloutId, scheduledAt) {
  const member = authenticatedMember_(memberId, deviceToken);
  const callout = records_(sheet_(TAB_CALLOUTS)).find(c =>
    String(c.calloutId) === String(calloutId) && String(c.status) === 'active' &&
    String(c.missionType).toUpperCase() === 'WARNO' &&
    parseJsonArray_(c.eligibleMemberIds).includes(String(memberId))
  );
  if (!callout) throw new Error('Active WARNO not found for this member');
  const response = records_(sheet_(TAB_RESPONSES)).filter(r =>
    String(r.calloutId) === String(calloutId) && String(r.memberId) === String(memberId)
  ).sort((a,b) => new Date(b.updatedAt) - new Date(a.updatedAt))[0];
  if (!response || String(response.status).toLowerCase() !== 'acknowledged') {
    throw new Error('Acknowledge the WARNO before setting a reminder');
  }
  const when = new Date(Number(scheduledAt));
  if (!Number.isFinite(when.getTime()) || when.getTime() <= Date.now()) throw new Error('Choose a future date and time');
  const device = records_(sheet_(TAB_DEVICES)).find(d =>
    String(d.memberId) === String(memberId) && String(d.deviceToken) === String(deviceToken) &&
    String(d.platform) === 'web' && String(d.fcmToken || '')
  );
  if (!device) throw new Error('Enable notifications on this iPhone before scheduling a reminder');
  cancelWarnoReminder_(memberId, deviceToken, calloutId);
  const trigger = ScriptApp.newTrigger('deliverWarnoReminder_').timeBased().at(when).create();
  const sh = sheet_(TAB_WARNO_REMINDERS);
  const reminderId = Utilities.getUuid();
  sh.appendRow([reminderId, String(memberId), String(deviceToken), String(calloutId), when, trigger.getUniqueId(), 'scheduled', new Date()]);
  return { scheduledAt: when.getTime(), reminderId: reminderId };
}

function cancelWarnoReminder_(memberId, deviceToken, calloutId) {
  authenticatedMember_(memberId, deviceToken);
  const sh = sheet_(TAB_WARNO_REMINDERS);
  const rows = records_(sh).filter(r =>
    String(r.memberId) === String(memberId) && String(r.deviceToken) === String(deviceToken) &&
    String(r.calloutId) === String(calloutId) && String(r.status) === 'scheduled'
  );
  const ids = new Set(rows.map(r => String(r.triggerUid)));
  ScriptApp.getProjectTriggers().forEach(t => { if (ids.has(String(t.getUniqueId()))) ScriptApp.deleteTrigger(t); });
  rows.forEach(r => {
    sh.getRange(r._row, headers_(sh).indexOf('status') + 1).setValue('cancelled');
  });
  return { cancelled: rows.length > 0 };
}

function deliverWarnoReminder_(event) {
  const triggerUid = String(event && event.triggerUid || '');
  if (!triggerUid) return;
  const sh = sheet_(TAB_WARNO_REMINDERS);
  const row = records_(sh).find(r => String(r.triggerUid) === triggerUid && String(r.status) === 'scheduled');
  if (!row) return;
  sh.getRange(row._row, headers_(sh).indexOf('status') + 1).setValue('sent');
  const callout = records_(sheet_(TAB_CALLOUTS)).find(c =>
    String(c.calloutId) === String(row.calloutId) && String(c.status) === 'active'
  );
  const response = records_(sheet_(TAB_RESPONSES)).filter(r =>
    String(r.calloutId) === String(row.calloutId) && String(r.memberId) === String(row.memberId)
  ).sort((a,b) => new Date(b.updatedAt) - new Date(a.updatedAt))[0];
  if (!callout || !response || String(response.status).toLowerCase() !== 'acknowledged') return;
  const device = records_(sheet_(TAB_DEVICES)).find(d =>
    String(d.memberId) === String(row.memberId) && String(d.deviceToken) === String(row.deviceToken) &&
    String(d.platform) === 'web' && String(d.fcmToken || '')
  );
  if (!device) return;
  const projectId = PropertiesService.getScriptProperties().getProperty('FIREBASE_PROJECT_ID');
  if (!projectId) throw new Error('FIREBASE_PROJECT_ID is not configured');
  const endpoint = 'https://fcm.googleapis.com/v1/projects/' + encodeURIComponent(projectId) + '/messages:send';
  const message = {
    token: String(device.fcmToken),
    notification: { title: 'WARNO Reminder', body: 'Your scheduled WARNO reminder.' },
    data: { calloutId: String(row.calloutId), event: 'warno_reminder' },
    webpush: {
      notification: {
        title: 'WARNO Reminder',
        body: 'Your scheduled WARNO reminder.',
        icon: 'https://quietsignal256.github.io/Callout/member/callout-icon.svg',
        badge: 'https://quietsignal256.github.io/Callout/member/callout-icon.svg',
        tag: 'warno-' + String(row.calloutId),
        requireInteraction: true
      },
      headers: { TTL: '86400', Urgency: 'high' },
      fcmOptions: { link: 'https://quietsignal256.github.io/Callout/member/' }
    }
  };
  const responsePush = UrlFetchApp.fetch(endpoint, {
    method: 'post', contentType: 'application/json', muteHttpExceptions: true,
    headers: { Authorization: 'Bearer ' + ScriptApp.getOAuthToken() },
    payload: JSON.stringify({ message: message })
  });
  if (responsePush.getResponseCode() < 200 || responsePush.getResponseCode() >= 300) {
    throw new Error('WARNO reminder push failed: HTTP ' + responsePush.getResponseCode() + ' ' + responsePush.getContentText());
  }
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
    .filter(m => String(m.active) !== 'false' && String(m.available) !== 'false' && records_(sheet_(TAB_DEVICES)).some(d => String(d.memberId) === String(m.memberId)));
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
      registered: records_(sheet_(TAB_DEVICES)).some(d => String(d.memberId) === String(m.memberId)), active: m.active, role: m.role || 'member', accessNumber: m.accessNumber || ''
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
  if (!value) {
    const devices = sheet_(TAB_DEVICES);
    records_(devices).filter(d => String(d.memberId) === String(memberId)).reverse().forEach(d => devices.deleteRow(d._row));
  }
  return { memberId: memberId, active: value };
}
function adminReissueInvite_(memberId) {
  const sh = sheet_(TAB_MEMBERS), row = records_(sh).find(r => String(r.memberId) === String(memberId));
  if (!row) throw new Error('Member not found');
  const number = generateAccessNumber_(), h = headers_(sh);
  sh.getRange(row._row, h.indexOf('accessNumber') + 1).setValue(number);
  sh.getRange(row._row, h.indexOf('active') + 1).setValue(true);
  return { memberId: memberId, accessNumber: number };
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
  const device = records_(sheet_(TAB_DEVICES)).find(d => String(d.memberId) === String(memberId) && String(d.deviceToken) === String(deviceToken));
  if (!member || !device || String(member.active) === 'false') throw new Error('Member device is not authorized');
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
function generateAccessNumber_() {
  const used = new Set(records_(sheet_(TAB_MEMBERS)).map(m => String(m.accessNumber || '')));
  let value = '';
  do { value = String(Math.floor(10000000 + Math.random() * 90000000)); } while (used.has(value));
  return value;
}
function assignMissingAccessNumbers_() {
  const sh = sheet_(TAB_MEMBERS);
  records_(sh).filter(m => !m.accessNumber).forEach(m => sh.getRange(m._row, ensureColumn_(sh, 'accessNumber')).setValue(generateAccessNumber_()));
}
function migrateLegacyDevices_() {
  const members = sheet_(TAB_MEMBERS), devices = sheet_(TAB_DEVICES);
  const known = new Set(records_(devices).map(d => String(d.deviceToken)));
  records_(members).forEach(m => {
    if (m.deviceToken && !known.has(String(m.deviceToken))) devices.appendRow([m.memberId, String(m.deviceToken), String(m.fcmToken || ''), String(m.fcmPlatform || 'android'), new Date()]);
  });
}
function randomCode_() {
  return Utilities.getUuid().replace(/-/g, '').substring(0, 10).toUpperCase();
}
function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
