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
var SETTLEMENT_TAB = 'GCash Settlement';
var SETTLEMENT_FIRST_ROW = 18; // B5 = starting balance, B6 = first GCash row that counts
var TO_STORE = 'Holder paid store', TO_HOLDER = 'Store paid holder';
var TERMINAL_TYPE = 'Terminal';
var LOAD_TYPE = 'Load';
var LOAD_TAB = 'Load';
var LOAD_COLS = 12; // Date … Notes
var EARLIER_ID = 'EARLIER'; // the starting balance, as an item that can be settled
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
      case 'recordLoad': return json_(recordLoad_(req));
      case 'recordTerminalSale': return json_(recordTerminalSale_(req));
      case 'settlement': return json_(settlement_());
      case 'recordSettlement': return json_(recordSettlement_(req));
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
      if (str_(r[cols.product])) products.push(product_(sh, cols, HEADER_ROW + 1 + i, r));
    }
  });
  return { ok: true, categories: categories, products: products, syncedAt: new Date().toISOString() };
}

function product_(sh, cols, row, r) {
  return {
    category: sh.getName(),
    row: row,
    product: str_(r[cols.product]),
    brand: str_(r[cols.brand]),
    size: str_(r[cols.size]),
    qty: num_(r[cols.qty]),
    price: num_(r[cols.price]),
    notes: cols.notes >= 0 ? str_(r[cols.notes]) : '',
    barcodes: splitBarcodes_(r[cols.barcode])
  };
}

/** Products that have this barcode. One search of the spreadsheet, instead of reading every category tab. */
function productsWithBarcode_(ss, barcode) {
  var colsOf = {}, found = [];
  ss.createTextFinder(barcode).findAll().forEach(function (cell) {
    var sh = cell.getSheet(), name = sh.getName(), row = cell.getRow();
    if (!Object.prototype.hasOwnProperty.call(colsOf, name)) colsOf[name] = categoryColumns_(sh);
    var cols = colsOf[name];
    if (!cols || row <= HEADER_ROW || cell.getColumn() !== cols.barcode + 1) return;
    var p = product_(sh, cols, row, sh.getRange(row, 1, 1, cols.width).getValues()[0]);
    if (p.product && p.barcodes.indexOf(barcode) >= 0) found.push(p); // not just part of a longer code
  });
  return found;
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

    // A forced link is made whatever other products have the barcode, so there is nothing to look up.
    if (!req.force) {
      var conflicts = productsWithBarcode_(ss, barcode).filter(function (p) {
        return !(p.category === req.category && p.row === row);
      });
      if (conflicts.length) {
        return { ok: false, error: 'BARCODE_IN_USE', message: 'Barcode is already linked to ' +
          conflicts.map(function (p) { return p.product; }).join(', ') + '.', conflicts: conflicts };
      }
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
 * req: { saleId, date: 'yyyy-mm-dd', time: 'HH:mm:ss', cash, items: [{ product, brand, size, qty, price, category?, row? }] }
 * Each item's Qty (stock) on its category tab goes down by what was sold, once per sale.
 */
function recordSale_(req) {
  var sale = parseSale_(req);
  return withLock_(function () { return appendSale_(sale); });
}

function parseSale_(req) {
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
    return [str_(it.product), str_(it.brand), str_(it.size), qty, price, lineTotal, str_(it.category), Number(it.row) || 0];
  });
  var hasCash = req.cash !== null && req.cash !== undefined && req.cash !== '';
  var cash = hasCash ? Number(req.cash) : '';
  if (hasCash && !(cash >= total)) throw err_('BAD_REQUEST', 'Cash is less than the sale total.');
  var change = hasCash ? round2_(cash - total) : '';
  var date = dateSerial_(req.date), time = timeSerial_(req.time);

  return { saleId: saleId, lines: lines, total: total, cash: cash, change: change, date: date, time: time };
}

/** Call inside withLock_. Does nothing when the sale is already on the sheet. */
function appendSale_(s) {
  var sh = tab_(SALES_TAB);
  if (idExists_(sh, s.saleId)) return { ok: true, duplicate: true, saleId: s.saleId, total: s.total };
  var rows = s.lines.map(function (l, i) {
    var first = i === 0;
    return [s.date, s.time, s.saleId, l[0], l[1], l[2], l[3], l[4], l[5],
      first ? s.total : '', first ? s.cash : '', first ? s.change : '', DEVICE];
  });
  var start = nextRow_(sh, SALES_COLS);
  ensureRows_(sh, start + rows.length - 1);
  sh.getRange(start, 1, rows.length, 1).setNumberFormat('yyyy-mm-dd');
  sh.getRange(start, 2, rows.length, 1).setNumberFormat('h:mm:ss');
  sh.getRange(start, 1, rows.length, SALES_COLS).setValues(rows);
  deductStock_(s.lines);
  return { ok: true, duplicate: false, saleId: s.saleId, total: s.total, change: s.change, row: start };
}

/**
 * Lowers each sold product's Qty. Skips services, products not on a category tab, and Qty cells that are blank,
 * not a number or a formula. Stock can go below 0, which shows the count on the sheet was off.
 */
function deductStock_(lines) {
  var ss = sheet_(), colsOf = {}, all = null;
  function cols(sh) {
    var n = sh.getName();
    if (!(n in colsOf)) colsOf[n] = categoryColumns_(sh);
    return colsOf[n];
  }
  lines.forEach(function (l) {
    if (l[1] === 'Service') return;
    var item = { product: l[0], brand: l[1], size: l[2], row: l[7] };
    var named = l[6] ? ss.getSheetByName(l[6]) : null;
    var tabs = named ? [named] : (all = all || ss.getSheets());
    for (var i = 0; i < tabs.length; i++) {
      var c = cols(tabs[i]);
      var row = c ? findProductRow_(tabs[i], c, item) : 0;
      if (!row) continue;
      var cell = tabs[i].getRange(row, c.qty + 1);
      var stock = cell.getValue();
      if (!cell.getFormula() && typeof stock === 'number') cell.setValue(round2_(stock - l[3]));
      return;
    }
  });
}

/**
 * A sale paid on the GCash terminal: the Sales rows plus one GCash row for what the holder now owes the store.
 * GCash keeps the convenience fee, so the Fee column is 0 and the fee never counts as profit.
 * Each tab is checked for its own ID, so a retry after a half-finished write completes it.
 * req: recordSale's fields (no cash) + { charged, refNo }
 */
function recordTerminalSale_(req) {
  var sale = parseSale_(req);
  if (sale.cash !== '') throw err_('BAD_REQUEST', 'A terminal sale has no cash.');
  if (!(sale.total > 0)) throw err_('BAD_REQUEST', 'A terminal sale needs an amount.');
  var charged = Number(req.charged);
  if (!(charged >= sale.total && isFinite(charged))) throw err_('BAD_REQUEST', 'Charged amount is less than the sale total.');
  var txnId = 'G' + sale.saleId.slice(1);
  return withLock_(function () {
    var gcash = tab_(GCASH_TAB);
    var result = appendSale_(sale);
    var duplicate = result.duplicate && idExists_(gcash, txnId);
    if (!idExists_(gcash, txnId)) {
      appendGcash_(gcash, [sale.date, sale.time, txnId, TERMINAL_TYPE, sale.total, 0, 'Terminal, on top', 0, sale.total,
        str_(req.refNo), '', DEVICE,
        'Sale ' + sale.saleId + ', charged ' + charged + ', GCash fee ' + round2_(charged - sale.total)]);
    }
    return { ok: true, duplicate: duplicate, saleId: sale.saleId, txnId: txnId, total: sale.total };
  });
}

// ---- Settlement with the GCash holder -------------------------------------------------------

function settlement_() {
  var s = settlementState_();
  return { ok: true, balance: s.balance, other: s.other,
    items: s.items.filter(function (i) { return i.remaining > 0; }) };
}

/**
 * What each side still owes, oldest first. A settlement whose Note names exactly one transaction ID pays that one;
 * any other settlement pays the oldest unpaid items. Balance is the same sum as the tab's "Current balance".
 */
function settlementState_() {
  var sh = tab_(SETTLEMENT_TAB), gc = tab_(GCASH_TAB), tz = sheet_().getSpreadsheetTimeZone();
  var start = num_(sh.getRange(5, 2).getValue()) || 0;
  var from = num_(sh.getRange(6, 2).getValue());
  if (!(from >= 2)) throw err_('NOT_CONFIGURED', 'B6 on ' + SETTLEMENT_TAB + ' must be the first GCash row to count.');
  var items = [], byId = {}, balance = start;
  function add(id, type, date, signed) {
    if (!signed) return;
    var item = { id: id, type: type, date: date, direction: signed > 0 ? TO_STORE : TO_HOLDER,
      amount: round2_(Math.abs(signed)), remaining: round2_(Math.abs(signed)) };
    items.push(item);
    byId[id] = item;
  }
  add(EARLIER_ID, 'Earlier balance', '', start);

  var last = gc.getLastRow();
  if (last >= from) {
    gc.getRange(from, 1, last - from + 1, 9).getValues().forEach(function (r, i) {
      var type = str_(r[3]), wallet = num_(r[8]) || 0;
      if (type !== 'Cash-in' && type !== 'Cash-out' && type !== TERMINAL_TYPE) return;
      balance += wallet;
      add(str_(r[2]) || 'ROW' + (from + i), type, dateText_(r[0], tz), wallet);
    });
  }
  // Loads are sent from the holder's account. Every row of the Load tab counts (it started after B6's row).
  var lt = sheet_().getSheetByName(LOAD_TAB), lastLoad = lt ? lt.getLastRow() : 0;
  if (lastLoad >= 2) {
    lt.getRange(2, 1, lastLoad - 1, 9).getValues().forEach(function (r, i) {
      var wallet = num_(r[8]) || 0;
      if (!str_(r[2]) && !wallet) return;
      balance += wallet;
      add(str_(r[2]) || 'LOADROW' + (2 + i), LOAD_TYPE, dateText_(r[0], tz), wallet);
    });
    // oldest first across both tabs; the earlier balance stays first
    var head = items.length && items[0].id === EARLIER_ID ? items.splice(0, 1) : [];
    items = head.concat(items.map(function (it, n) { return [it, n]; }).sort(function (a, b) {
      return a[0].date < b[0].date ? -1 : a[0].date > b[0].date ? 1 : a[1] - b[1];
    }).map(function (p) { return p[0]; }));
  }

  function pay(item, amount) {
    var p = Math.min(item.remaining, amount);
    item.remaining = round2_(item.remaining - p);
    return round2_(amount - p);
  }
  var loose = {};
  loose[TO_STORE] = 0;
  loose[TO_HOLDER] = 0;
  settlementRows_(sh).forEach(function (r) {
    var dir = str_(r[1]), amount = num_(r[2]) || 0;
    if (dir !== TO_STORE && dir !== TO_HOLDER) return;
    balance += dir === TO_STORE ? -amount : amount;
    var ids = str_(r[3]).split(/[^A-Za-z0-9]+/).filter(function (t, n, all) {
      return Object.prototype.hasOwnProperty.call(byId, t) && all.indexOf(t) === n && byId[t].direction === dir;
    });
    loose[dir] += ids.length === 1 ? pay(byId[ids[0]], amount) : amount;
  });
  items.forEach(function (i) { loose[i.direction] = pay(i, loose[i.direction]); });

  balance = round2_(balance);
  var listed = items.reduce(function (n, i) { return n + (i.direction === TO_STORE ? i.remaining : -i.remaining); }, 0);
  return { items: items, balance: balance, other: round2_(balance - listed) };
}

function settlementRows_(sh) {
  var last = sh.getLastRow();
  return last < SETTLEMENT_FIRST_ROW ? [] : sh.getRange(SETTLEMENT_FIRST_ROW, 1, last - SETTLEMENT_FIRST_ROW + 1, 4).getValues();
}

/**
 * Logs one settlement row per item. When items in both directions are settled together, both rows are
 * logged in full and only the difference changes hands.
 * req: { settlementId, date, lines: [{ id, direction, amount }] }
 */
function recordSettlement_(req) {
  var sid = str_(req.settlementId);
  if (!/^P[A-Z0-9]{8,}$/.test(sid)) throw err_('BAD_REQUEST', 'Invalid settlementId.');
  var date = dateSerial_(req.date), lines = req.lines || [];
  if (!lines.length) throw err_('BAD_REQUEST', 'Nothing to settle.');
  return withLock_(function () {
    var sh = tab_(SETTLEMENT_TAB);
    if (settlementRows_(sh).some(function (r) { return str_(r[3]).indexOf(sid) >= 0; })) return { ok: true, duplicate: true };
    var items = settlementState_().items, seen = {};
    var rows = lines.map(function (l) {
      var item = items.filter(function (i) { return i.id === l.id && i.direction === l.direction; })[0];
      var amount = round2_(Number(l.amount));
      if (!item || seen[l.id] || !(amount > 0)) throw err_('BAD_REQUEST', 'Invalid settlement line.');
      if (amount > item.remaining) throw err_('CHANGED', 'The unpaid amounts changed. Check them and try again.');
      seen[l.id] = true;
      return [date, item.direction, amount, item.id + ' ' + sid];
    });
    var start = Math.max(SETTLEMENT_FIRST_ROW, nextRow_(sh, 4));
    ensureRows_(sh, start + rows.length - 1);
    sh.getRange(start, 1, rows.length, 1).setNumberFormat('yyyy-mm-dd');
    sh.getRange(start, 1, rows.length, 4).setValues(rows);
    return { ok: true, duplicate: false, row: start };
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
    var row = [date, time, txnId, req.type, amount, fee, req.feePaid, flows.drawer, flows.wallet,
      str_(req.refNo), str_(req.customerNo), DEVICE, str_(req.notes)];
    var start = appendGcash_(sh, row);
    return { ok: true, duplicate: false, txnId: txnId, drawer: flows.drawer, wallet: flows.wallet, row: start };
  });
}

function appendGcash_(sh, row) {
  var start = nextRow_(sh, GCASH_COLS);
  ensureRows_(sh, start);
  sh.getRange(start, 1).setNumberFormat('yyyy-mm-dd');
  sh.getRange(start, 2).setNumberFormat('h:mm:ss');
  sh.getRange(start, 10, 1, 2).setNumberFormat('@');
  sh.getRange(start, 1, 1, GCASH_COLS).setValues([row]);
  return start;
}

/**
 * Appends one prepaid load to the Load tab. The load is sent from the GCash holder's account, so the store owes the
 * holder the load plus GCash's fee; the customer pays the load plus the store's charge in cash.
 * req: { loadId, date, time, amount, charge, gcashFee: 0|1, customerNo, notes }
 */
function recordLoad_(req) {
  var id = str_(req.loadId);
  if (!/^L[A-Z0-9]{8,}$/.test(id)) throw err_('BAD_REQUEST', 'Invalid loadId.');
  var amount = Number(req.amount), charge = Number(req.charge), gcashFee = Number(req.gcashFee) || 0;
  if (!(amount > 0) || !isFinite(amount)) throw err_('BAD_REQUEST', 'Invalid load amount.');
  if (gcashFee !== 0 && gcashFee !== 1) throw err_('BAD_REQUEST', 'GCash load fee must be 0 or 1.');
  if (charge !== loadCharge(amount, gcashFee)) throw err_('BAD_REQUEST', 'Load charge should be ' + loadCharge(amount, gcashFee) + '.');
  var date = dateSerial_(req.date), time = timeSerial_(req.time);
  return withLock_(function () {
    var sh = tab_(LOAD_TAB);
    if (idExists_(sh, id)) return { ok: true, duplicate: true, loadId: id };
    var start = nextRow_(sh, LOAD_COLS);
    ensureRows_(sh, start);
    sh.getRange(start, 1).setNumberFormat('yyyy-mm-dd');
    sh.getRange(start, 2).setNumberFormat('h:mm:ss');
    sh.getRange(start, 10).setNumberFormat('@');
    sh.getRange(start, 1, 1, LOAD_COLS).setValues([[date, time, id, amount, charge, gcashFee, round2_(charge - gcashFee),
      round2_(amount + charge), -round2_(amount + gcashFee), str_(req.customerNo), DEVICE, str_(req.notes)]]);
    return { ok: true, duplicate: false, loadId: id, row: start };
  });
}

/** The store's charge for a load; mirrors Load.charge in the app. */
function loadCharge(amount, gcashFee) {
  if (amount <= 0) return 0;
  if (amount >= 100) return 10;
  return gcashFee >= 1 ? 5 : 7;
}

/** Cash drawer / wallet movement for a GCash transaction (mirrors the app's logic). */
function gcashFlows(type, feePaid, amount, fee) {
  if (type === 'Cash-in' && feePaid === 'Cash, on top') return { drawer: amount + fee, wallet: -amount };
  if (type === 'Cash-out' && feePaid === 'Deducted') return { drawer: -(amount - fee), wallet: amount };
  if (type === 'Cash-out' && feePaid === 'Cash, on top') return { drawer: -(amount - fee), wallet: amount };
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

/** Adds rows when the tab's grid is full. */
function ensureRows_(sh, row) {
  var max = sh.getMaxRows();
  if (row > max) sh.insertRowsAfter(max, row - max + 100);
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

/** A date cell's value as yyyy-mm-dd. */
function dateText_(v, tz) {
  if (v && typeof v.getTime === 'function') return Utilities.formatDate(v, tz, 'yyyy-MM-dd');
  if (typeof v === 'number') return new Date(Date.UTC(1899, 11, 30) + Math.floor(v) * 86400000).toISOString().slice(0, 10);
  return str_(v);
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
