/**
 * Outsmart247 Scanner — Google Apps Script backend.
 *
 * Deployed as a web app (Execute as: Me, Who has access: Anyone). Every request must carry the
 * shared API key stored in Script Properties. The sheet is shared with another app, so this script
 * only ever APPENDS rows to Sales / GCash and writes the Barcode column of category tabs.
 *
 * Script Properties:
 *   SHEET_ID  – the spreadsheet ID (from its URL)
 *   API_KEY   – shared secret; run setup() once to generate it
 */

var DEVICE = 'Scanner';
var HEADER_ROW = 4;
var SALES_TAB = 'Sales';
var GCASH_TAB = 'GCash';
var SALES_COLS = 13; // Date … Device
var GCASH_COLS = 13; // Date … Notes
var ID_SCAN_ROWS = 3000; // how far back to look for an existing Sale/Txn ID (idempotency)

// ---------------------------------------------------------------------------------------------
// Entry points
// ---------------------------------------------------------------------------------------------

function doGet(e) {
  return handle_(e && e.parameter ? e.parameter : {});
}

function doPost(e) {
  var body = {};
  try {
    body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
  } catch (err) {
    return json_({ ok: false, error: 'BAD_JSON', message: 'Request body is not valid JSON.' });
  }
  return handle_(body);
}

/** Run once from the editor: creates an API key if none exists and logs it. */
function setup() {
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty('API_KEY')) {
    props.setProperty('API_KEY', Utilities.getUuid().replace(/-/g, ''));
  }
  Logger.log('API key: ' + props.getProperty('API_KEY'));
  if (!props.getProperty('SHEET_ID')) {
    Logger.log('Now set the SHEET_ID script property (Project Settings → Script properties).');
    return;
  }
  try {
    Logger.log('Sheet OK: ' + SpreadsheetApp.openById(props.getProperty('SHEET_ID')).getName());
  } catch (err) {
    Logger.log('Could not open the sheet — check SHEET_ID: ' + err);
  }
}

/**
 * Run from the editor to see what THIS project is configured with. If the web app URL logged here differs
 * from the one the app/browser uses, you're editing a different Apps Script project than the deployed one.
 */
function showConfig() {
  var props = PropertiesService.getScriptProperties().getProperties();
  Logger.log('Script properties in this project: ' + JSON.stringify(Object.keys(props)));
  Logger.log('API_KEY = [' + (props.API_KEY || '(missing)') + ']  (brackets show any spaces)');
  Logger.log('SHEET_ID = [' + (props.SHEET_ID || '(missing)') + ']');
  try {
    Logger.log('This project\'s web app URL: ' + (ScriptApp.getService().getUrl() || '(not deployed)'));
  } catch (err) {
    Logger.log('(Could not read the web app URL: ' + err + ')');
  }
}

function handle_(req) {
  try {
    var key = str_(PropertiesService.getScriptProperties().getProperty('API_KEY'));
    if (!key || str_(req.key) !== key) {
      // Lengths only (never the key itself) to help spot copy/paste problems.
      return json_({
        ok: false, error: 'UNAUTHORIZED', message: 'Wrong or missing API key.',
        keySetInScript: !!key, scriptKeyLength: key.length, receivedKeyLength: str_(req.key).length
      });
    }
    switch (req.action) {
      case 'ping': return json_(ping_());
      case 'products': return json_(products_());
      case 'linkBarcode': return json_(linkBarcode_(req));
      case 'recordSale': return json_(recordSale_(req));
      case 'recordGcash': return json_(recordGcash_(req));
      default: return json_({ ok: false, error: 'UNKNOWN_ACTION', message: 'Unknown action: ' + req.action });
    }
  } catch (err) {
    var code = err && err.code ? err.code : 'SERVER_ERROR';
    return json_({ ok: false, error: code, message: String(err && err.message ? err.message : err) });
  }
}

// ---------------------------------------------------------------------------------------------
// Actions
// ---------------------------------------------------------------------------------------------

function ping_() {
  var ss = sheet_();
  return { ok: true, sheetTitle: ss.getName(), timeZone: ss.getSpreadsheetTimeZone(), serverTime: new Date().toISOString() };
}

function products_() {
  var ss = sheet_();
  var products = [];
  var categories = [];
  ss.getSheets().forEach(function (sh) {
    var cols = categoryColumns_(sh);
    if (!cols) return;
    categories.push(sh.getName());
    var last = sh.getLastRow();
    if (last <= HEADER_ROW) return;
    var values = sh.getRange(HEADER_ROW + 1, 1, last - HEADER_ROW, cols.width).getValues();
    for (var i = 0; i < values.length; i++) {
      var r = values[i];
      var name = str_(r[cols.product]);
      if (!name) continue;
      products.push({
        category: sh.getName(),
        row: HEADER_ROW + 1 + i,
        product: name,
        brand: str_(r[cols.brand]),
        size: str_(r[cols.size]),
        qty: num_(r[cols.qty]),
        price: num_(r[cols.price]),
        notes: cols.notes >= 0 ? str_(r[cols.notes]) : '',
        barcodes: splitBarcodes_(r[cols.barcode])
      });
    }
  });
  return { ok: true, categories: categories, products: products, syncedAt: new Date().toISOString() };
}

/**
 * Adds a barcode to a product's Barcode cell.
 * req: { category, row, product, brand, size, barcode, force }
 * Fails with BARCODE_IN_USE (listing conflicts) when another product already has it, unless force.
 */
function linkBarcode_(req) {
  var barcode = normalizeBarcode_(req.barcode);
  if (!barcode) throw err_('BAD_REQUEST', 'Missing barcode.');
  if (!req.category || !req.product) throw err_('BAD_REQUEST', 'Missing product.');

  return withLock_(function () {
    var ss = sheet_();
    var sh = ss.getSheetByName(req.category);
    var cols = sh && categoryColumns_(sh);
    if (!cols) throw err_('NOT_FOUND', 'Category tab not found: ' + req.category);

    var row = findProductRow_(sh, cols, req);
    if (!row) throw err_('NOT_FOUND', 'Product not found on ' + req.category + ': ' + req.product);

    var conflicts = products_().products.filter(function (p) {
      return p.barcodes.indexOf(barcode) >= 0 && !(p.category === req.category && p.row === row);
    });
    if (conflicts.length && !req.force) {
      return { ok: false, error: 'BARCODE_IN_USE', message: 'Barcode is already linked to another product.', conflicts: conflicts };
    }

    var cell = sh.getRange(row, cols.barcode + 1);
    var current = splitBarcodes_(cell.getValue());
    if (current.indexOf(barcode) >= 0) {
      return { ok: true, alreadyLinked: true, row: row, barcodes: current };
    }
    current.push(barcode);
    cell.setNumberFormat('@').setValue(current.join(', '));
    return { ok: true, alreadyLinked: false, row: row, barcodes: current };
  });
}

/**
 * Appends one sale (one row per item) to the Sales tab.
 * req: { saleId, date: 'yyyy-mm-dd', time: 'HH:mm:ss', cash, items: [{ product, brand, size, qty, price }] }
 */
function recordSale_(req) {
  var saleId = str_(req.saleId);
  if (!/^S[A-Z0-9]{8,}$/.test(saleId)) throw err_('BAD_REQUEST', 'Invalid saleId.');
  var items = req.items || [];
  if (!items.length) throw err_('BAD_REQUEST', 'Sale has no items.');

  var total = 0;
  var lines = items.map(function (it) {
    var qty = Number(it.qty), price = Number(it.price);
    if (!str_(it.product) || !(qty > 0) || !(price >= 0)) throw err_('BAD_REQUEST', 'Invalid item: ' + JSON.stringify(it));
    var lineTotal = round2_(qty * price);
    total = round2_(total + lineTotal);
    return [str_(it.product), str_(it.brand), str_(it.size), qty, price, lineTotal];
  });
  var hasCash = req.cash !== null && req.cash !== undefined && req.cash !== '';
  var cash = hasCash ? Number(req.cash) : '';
  if (hasCash && !(cash >= total)) throw err_('BAD_REQUEST', 'Cash is less than the sale total.');
  var change = hasCash ? round2_(cash - total) : '';
  var date = dateSerial_(req.date), time = timeSerial_(req.time);

  return withLock_(function () {
    var sh = tab_(SALES_TAB);
    if (idExists_(sh, saleId)) return { ok: true, duplicate: true, saleId: saleId, total: total };
    var rows = lines.map(function (l, i) {
      var first = i === 0;
      return [date, time, saleId, l[0], l[1], l[2], l[3], l[4], l[5],
        first ? total : '', first ? cash : '', first ? change : '', DEVICE];
    });
    var start = nextRow_(sh, SALES_COLS);
    sh.getRange(start, 1, rows.length, 1).setNumberFormat('yyyy-mm-dd');
    sh.getRange(start, 2, rows.length, 1).setNumberFormat('h:mm:ss');
    sh.getRange(start, 1, rows.length, SALES_COLS).setValues(rows);
    return { ok: true, duplicate: false, saleId: saleId, total: total, change: change, row: start };
  });
}

/**
 * Appends one GCash transaction. Cash Drawer / GCash Wallet are computed here.
 * req: { txnId, date, time, type: 'Cash-in'|'Cash-out', amount, fee, feePaid, refNo, customerNo, notes }
 */
function recordGcash_(req) {
  var txnId = str_(req.txnId);
  if (!/^G[A-Z0-9]{8,}$/.test(txnId)) throw err_('BAD_REQUEST', 'Invalid txnId.');
  var amount = Number(req.amount), fee = Number(req.fee);
  if (!(amount > 0) || !(fee >= 0)) throw err_('BAD_REQUEST', 'Invalid amount or fee.');
  var flows = gcashFlows(req.type, req.feePaid, amount, fee);
  var date = dateSerial_(req.date), time = timeSerial_(req.time);

  return withLock_(function () {
    var sh = tab_(GCASH_TAB);
    if (idExists_(sh, txnId)) return { ok: true, duplicate: true, txnId: txnId };
    var start = nextRow_(sh, GCASH_COLS);
    var row = [date, time, txnId, req.type, amount, fee, req.feePaid, flows.drawer, flows.wallet,
      str_(req.refNo), str_(req.customerNo), DEVICE, str_(req.notes)];
    sh.getRange(start, 1).setNumberFormat('yyyy-mm-dd');
    sh.getRange(start, 2).setNumberFormat('h:mm:ss');
    sh.getRange(start, 10, 1, 2).setNumberFormat('@');
    sh.getRange(start, 1, 1, GCASH_COLS).setValues([row]);
    return { ok: true, duplicate: false, txnId: txnId, drawer: flows.drawer, wallet: flows.wallet, row: start };
  });
}

/** Cash drawer / wallet movement for a GCash transaction (mirrors the app's logic). */
function gcashFlows(type, feePaid, amount, fee) {
  if (type === 'Cash-in' && feePaid === 'Cash, on top') return { drawer: amount + fee, wallet: -amount };
  if (type === 'Cash-out' && feePaid === 'Deducted') return { drawer: -(amount - fee), wallet: amount };
  if (type === 'Cash-out' && feePaid === 'Via GCash, on top') return { drawer: -amount, wallet: amount + fee };
  throw err_('BAD_REQUEST', 'Unsupported type / fee paid: ' + type + ' / ' + feePaid);
}

// ---------------------------------------------------------------------------------------------
// Sheet helpers
// ---------------------------------------------------------------------------------------------

function sheet_() {
  var id = PropertiesService.getScriptProperties().getProperty('SHEET_ID');
  if (!id) throw err_('NOT_CONFIGURED', 'SHEET_ID script property is not set.');
  return SpreadsheetApp.openById(id);
}

function tab_(name) {
  var sh = sheet_().getSheetByName(name);
  if (!sh) throw err_('NOT_FOUND', 'Tab not found: ' + name);
  return sh;
}

/** Column indexes (0-based) of a category tab, or null when the tab isn't a price-list tab. */
function categoryColumns_(sh) {
  if (sh.getLastRow() < HEADER_ROW || sh.getLastColumn() < 1) return null;
  var width = Math.min(sh.getLastColumn(), 30);
  var headers = sh.getRange(HEADER_ROW, 1, 1, width).getValues()[0].map(function (h) { return str_(h).toLowerCase(); });
  function find(prefix) {
    for (var i = 0; i < headers.length; i++) if (headers[i].indexOf(prefix) === 0) return i;
    return -1;
  }
  var cols = {
    product: find('product'), brand: find('brand'), size: find('size'), qty: find('qty'),
    price: find('selling price'), notes: find('notes'), barcode: find('barcode')
  };
  if (cols.product !== 0 || cols.brand < 0 || cols.size < 0 || cols.qty < 0 || cols.price < 0 || cols.barcode < 0) return null;
  cols.width = Math.max(cols.product, cols.brand, cols.size, cols.qty, cols.price, cols.notes, cols.barcode) + 1;
  return cols;
}

/** Row number of the product: the given row if it still matches, otherwise search the tab. */
function findProductRow_(sh, cols, req) {
  var key = [str_(req.product), str_(req.brand), str_(req.size)].join('|');
  function rowKey(r) { return [str_(r[cols.product]), str_(r[cols.brand]), str_(r[cols.size])].join('|'); }
  var hint = Number(req.row);
  if (hint > HEADER_ROW && hint <= sh.getLastRow()) {
    if (rowKey(sh.getRange(hint, 1, 1, cols.width).getValues()[0]) === key) return hint;
  }
  var last = sh.getLastRow();
  if (last <= HEADER_ROW) return 0;
  var values = sh.getRange(HEADER_ROW + 1, 1, last - HEADER_ROW, cols.width).getValues();
  for (var i = 0; i < values.length; i++) if (rowKey(values[i]) === key) return HEADER_ROW + 1 + i;
  return 0;
}

/** First empty row after the last row that has anything in the first `width` columns. */
function nextRow_(sh, width) {
  var last = sh.getLastRow();
  if (last < 1) return 1;
  var values = sh.getRange(1, 1, last, width).getValues();
  for (var r = values.length - 1; r >= 0; r--) {
    if (values[r].some(function (v) { return v !== '' && v !== null; })) return r + 2;
  }
  return 2;
}

function idExists_(sh, id) {
  var last = sh.getLastRow();
  if (last < 2) return false;
  var from = Math.max(2, last - ID_SCAN_ROWS + 1);
  var ids = sh.getRange(from, 3, last - from + 1, 1).getValues();
  for (var i = 0; i < ids.length; i++) if (ids[i][0] === id) return true;
  return false;
}

function withLock_(fn) {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(20000)) throw err_('BUSY', 'The sheet is busy, try again.');
  try {
    var result = fn();
    SpreadsheetApp.flush();
    return result;
  } finally {
    lock.releaseLock();
  }
}

// ---------------------------------------------------------------------------------------------
// Value helpers
// ---------------------------------------------------------------------------------------------

/** 'yyyy-mm-dd' → spreadsheet date serial (days since 1899-12-30), independent of time zones. */
function dateSerial_(s) {
  var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(str_(s));
  if (!m) throw err_('BAD_REQUEST', 'Invalid date: ' + s);
  return (Date.UTC(+m[1], +m[2] - 1, +m[3]) - Date.UTC(1899, 11, 30)) / 86400000;
}

/** 'HH:mm:ss' → fraction of a day. */
function timeSerial_(s) {
  var m = /^(\d{1,2}):(\d{2}):(\d{2})$/.exec(str_(s));
  if (!m) throw err_('BAD_REQUEST', 'Invalid time: ' + s);
  return (+m[1] * 3600 + +m[2] * 60 + +m[3]) / 86400;
}

function splitBarcodes_(v) {
  return str_(v).split(/[,;\s]+/).map(normalizeBarcode_).filter(function (b) { return b; });
}

function normalizeBarcode_(v) {
  return str_(v).replace(/[^0-9A-Za-z]/g, '').toUpperCase();
}

function str_(v) {
  return v === null || v === undefined ? '' : String(v).trim();
}

function num_(v) {
  if (v === '' || v === null || v === undefined) return null;
  var n = Number(v);
  return isNaN(n) ? null : n;
}

function round2_(n) {
  return Math.round(n * 100) / 100;
}

function err_(code, message) {
  var e = new Error(message);
  e.code = code;
  return e;
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
