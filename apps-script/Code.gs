/**
 * WordBankTracker: Google Sheet receiver.
 *
 * Paste this into Extensions > Apps Script of a NEW, blank Google Sheet.
 * The in-game "Copy Script" button fills in TOKEN for you; if you copied this
 * from GitHub instead, open the mod's setup screen and use that button.
 *
 * Deploy > New deployment > Web app
 *   Execute as: Me
 *   Who has access: Anyone
 *
 * "Anyone" is required so the mod can post without a Google login. Requests
 * without the secret TOKEN below are rejected, and this script can only touch
 * the sheet it is attached to.
 */
const TOKEN = 'PASTE_YOUR_TOKEN_HERE';
const SHEET_NAME = 'Wordbank Recipes';
const MAX_ROWS = 10000;
const MAX_COLS = 60;
const MAX_CELL_CHARS = 2000;
const HEX_COLOR = /^#[0-9A-F]{6}$/;

function doPost(e) {
  let body;
  try {
    body = JSON.parse(e.postData.contents);
  } catch (err) {
    return reply({ ok: false, error: 'bad request' });
  }

  if (!isAuthorized(body)) return reply({ ok: false, error: 'unauthorized' });

  if (body.action === 'ping') return reply({ ok: true });
  if (body.action === 'sync') return reply(sync(body));
  return reply({ ok: false, error: 'unknown action' });
}

function doGet() {
  return reply({ ok: true, app: 'WordBankTracker' });
}

function isAuthorized(body) {
  if (!body || typeof body.token !== 'string') return false;
  if (!/^[0-9a-f]{64}$/.test(TOKEN)) return false;
  return body.token === TOKEN;
}

function sync(body) {
  const header = body.header;
  const rows = body.rows;
  const colors = body.colors;

  if (!Array.isArray(header) || !Array.isArray(rows) || !Array.isArray(colors)) {
    return { ok: false, error: 'bad payload' };
  }
  if (header.length === 0 || header.length > MAX_COLS || rows.length > MAX_ROWS) {
    return { ok: false, error: 'payload too large' };
  }
  const width = header.length;
  const data = [header].concat(rows).map(function (row) {
    const out = [];
    for (let i = 0; i < width; i++) {
      out.push(safeCell(Array.isArray(row) ? row[i] : ''));
    }
    return out;
  });

  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sheet = ss.getSheetByName(SHEET_NAME) || ss.insertSheet(SHEET_NAME);
    sheet.clear();
    sheet.getRange(1, 1, data.length, width).setValues(data);

    sheet.getRange(1, 1, 1, width)
      .setFontWeight('bold')
      .setBackground('#C47546')
      .setFontColor('#FFFFFF');
    sheet.setFrozenRows(1);

    if (rows.length > 0) {
      const backgrounds = [];
      const fonts = [];
      for (let i = 0; i < rows.length; i++) {
        const c = String(colors[i] || '').toUpperCase();
        const bg = HEX_COLOR.test(c) ? c : '#FFFFFF';
        backgrounds.push([bg]);
        fonts.push([isDark(bg) ? '#FFFFFF' : '#000000']);
      }
      const nameRange = sheet.getRange(2, 1, rows.length, 1);
      nameRange.setBackgrounds(backgrounds);
      nameRange.setFontColors(fonts);
    }
    sheet.autoResizeColumns(1, Math.min(width, 2));
  } finally {
    lock.releaseLock();
  }
  return { ok: true, rows: rows.length };
}

// Stops values like "=IMPORTXML(...)" from being run as formulas.
function safeCell(value) {
  let s = value === null || value === undefined ? '' : String(value);
  if (s.length > MAX_CELL_CHARS) s = s.substring(0, MAX_CELL_CHARS);
  if (/^[=+\-@\t\r]/.test(s)) s = "'" + s;
  return s;
}

function isDark(hex) {
  const r = parseInt(hex.substring(1, 3), 16);
  const g = parseInt(hex.substring(3, 5), 16);
  const b = parseInt(hex.substring(5, 7), 16);
  return 0.299 * r + 0.587 * g + 0.114 * b < 128;
}

function reply(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
