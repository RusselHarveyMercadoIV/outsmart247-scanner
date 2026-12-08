// Runs backend/Code.gs against an in-memory mock of the sheet.  Usage: node --test backend/test
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

function makeSheet(name, rows) {
  const data = rows.map((r) => r.slice());
  const formats = {};
  const lastRow = () => {
    for (let r = data.length - 1; r >= 0; r--) if ((data[r] || []).some((v) => v !== '' && v != null)) return r + 1;
    return 0;
  };
  const sheet = {
    data, formats,
    getName: () => name,
    getLastRow: lastRow,
    getMaxRows: () => Math.max(1000, data.length),
    insertRowsAfter() {},
    getLastColumn: () => Math.max(0, ...data.map((r) => r.length)),
    getRange(row, col, nr = 1, nc = 1) {
      return {
        getValues() {
          const out = [];
          for (let r = 0; r < nr; r++) {
            const src = data[row - 1 + r] || [];
            const line = [];
            for (let c = 0; c < nc; c++) line.push(src[col - 1 + c] === undefined ? '' : src[col - 1 + c]);
            out.push(line);
          }
          return out;
        },
        getValue() { return this.getValues()[0][0]; },
        getFormula() { return ''; },
        setValues(vals) {
          vals.forEach((line, r) => {
            while (data.length < row + r) data.push([]);
            line.forEach((v, c) => { data[row - 1 + r][col - 1 + c] = v; });
          });
          return this;
        },
        setValue(v) { return this.setValues([[v]]); },
        setNumberFormat(f) {
          for (let r = 0; r < nr; r++) for (let c = 0; c < nc; c++) formats[`${row + r},${col + c}`] = f;
          return this;
        },
      };
    },
  };
  return sheet;
}

const CAT_HEADER = ['Product', 'Brand', 'Size / Unit', 'Qty', 'Cost Price (₱)', 'Custom Markup % (optional)',
  'Markup Used', 'Selling Price (₱)', 'Profit per Unit (₱)', 'Notes', 'Barcode'];
const intro = (t) => [[t], ['Yellow cells are inputs.'], ['Markup in use: 30%']];

function load() {
  const sheets = [
    makeSheet('Search', [['Product Search'], ['Type here', 'x'], [''], ['Category', 'Product', 'Brand']]),
    makeSheet('Snacks', [...intro('Snacks'), CAT_HEADER,
      ['Oreo Chocolate', 'Oreo', '26.25g (pack of 9)', 27, 7.64, '', 0.3, 10, 2.36, '', '8992760223022'],
      ['Choco Mucho Dark', 'Choco Mucho', 'Per piece (pack of 10)', 20, 9.13, '', 0.3, 12, 2.88],
      ['Rebisco Crackers', 'Rebisco', 'Pack of 10', 0, 59.75, '', 0.3, 78, 18.25, 'Shared', '3311173'],
      ['Rebisco Crackers', 'Rebisco', 'Per piece (pack of 10)', 20, 5.98, '', 0.3, 8, 2.03, '', '3311173'],
      ['Sun Reo Biscuits', 'Sun Reo', 'Per piece', 120, 9.5, '', 0.3, 12, 2.5, '', '4806510050520, 4806510050513'],
    ]),
    makeSheet('Sales', [
      ['Date', 'Time', 'Sale ID', 'Product', 'Brand', 'Size', 'Qty', 'Price', 'Line Total', 'Sale Total', 'Cash', 'Change', 'Device'],
      [46345, 0.49, 'SMWN0C4GWRR2', 'Boom Boom Choco', 'Selecta', '60ml', 1, 20, 20, 20, 100, 80, 'Phone'],
    ]),
    makeSheet('GCash', [
      ['Date', 'Time', 'Txn ID', 'Type', 'Amount', 'Fee', 'Fee Paid', 'Cash Drawer', 'GCash Wallet', 'Ref No.', 'Customer No.', 'Device', 'Notes'],
    ]),
    makeSheet('Load', [['Date', 'Time', 'Load ID', 'Load Amount', 'Charge', 'GCash Fee', 'Profit', 'Cash Drawer', 'GCash Wallet',
      'Customer No.', 'Device', 'Notes']]),
    makeSheet('GCash Settlement', [['GCash settlement'], [], [], ['Inputs'], ['Starting balance', 2500], ['Count from row', 2],
      [], [], [], [], [], [], [], [], [], ['Settlements'], ['Date', 'Direction', 'Amount', 'Note']]),
  ];
  const ss = {
    getName: () => 'Convenience Store Price List',
    getSpreadsheetTimeZone: () => 'Asia/Manila',
    getSheets: () => sheets,
    createTextFinder: (text) => ({ findAll: () => sheets.flatMap((sh) => sh.data.flatMap((line, r) => line.flatMap((v, c) =>
      (String(v ?? '').toLowerCase().includes(text.toLowerCase())
        ? [{ getSheet: () => sh, getRow: () => r + 1, getColumn: () => c + 1 }] : [])))) }),
    getSheetByName: (n) => sheets.find((s) => s.getName() === n) || null,
  };
  const props = { SHEET_ID: 'sheet-id', API_KEY: 'secret' };
  const ctx = {
    PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => props[k] || null, setProperty: (k, v) => { props[k] = v; } }) },
    SpreadsheetApp: { openById: () => ss, flush() {} },
    LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
    ContentService: { MimeType: { JSON: 'json' }, createTextOutput: (s) => ({ setMimeType: () => JSON.parse(s) }) },
    Utilities: { getUuid: () => '1234-5678' },
    Logger: { log() {} },
    console,
  };
  vm.createContext(ctx);
  vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'Code.gs'), 'utf8'), ctx);
  const call = (body) => ctx.doPost({ postData: { contents: JSON.stringify({ key: 'secret', ...body }) } });
  return { ctx, call, sheet: (n) => ss.getSheetByName(n) };
}

test('rejects a wrong key', () => {
  const { ctx } = load();
  const res = ctx.doPost({ postData: { contents: JSON.stringify({ key: 'nope', action: 'ping' }) } });
  assert.equal(res.error, 'UNAUTHORIZED');
});

test('products reads category tabs only, with barcodes split', () => {
  const { call } = load();
  const res = call({ action: 'products' });
  assert.equal(res.ok, true);
  assert.deepEqual(res.categories, ['Snacks']);
  assert.equal(res.products.length, 5);
  const oreo = res.products[0];
  assert.deepEqual([oreo.category, oreo.row, oreo.product, oreo.price, oreo.qty], ['Snacks', 5, 'Oreo Chocolate', 10, 27]);
  assert.deepEqual(res.products[4].barcodes, ['4806510050520', '4806510050513']);
  assert.deepEqual(res.products[1].barcodes, []);
});

test('recordSale appends rows in the existing format and is idempotent', () => {
  const { call, sheet } = load();
  const req = {
    action: 'recordSale', saleId: 'SMX0ABCDEF12', date: '2026-11-28', time: '17:05:09', cash: 100,
    items: [
      { product: 'Oreo Chocolate', brand: 'Oreo', size: '26.25g (pack of 9)', qty: 2, price: 10 },
      { product: 'Print B&W', brand: 'Service', size: 'Long, per page', qty: 3, price: 7 },
    ],
  };
  const res = call(req);
  assert.equal(res.ok, true, res.message);
  assert.equal(res.total, 41);
  assert.equal(sheet('Snacks').data[4][3], 25); // Oreo stock 27 - 2
  const s = sheet('Sales');
  assert.equal(s.getLastRow(), 4);
  assert.deepEqual(s.data[2], [46354, (17 * 3600 + 5 * 60 + 9) / 86400, 'SMX0ABCDEF12', 'Oreo Chocolate', 'Oreo',
    '26.25g (pack of 9)', 2, 10, 20, 41, 100, 59, 'Scanner']);
  assert.deepEqual(s.data[3].slice(3, 13), ['Print B&W', 'Service', 'Long, per page', 3, 7, 21, '', '', '', 'Scanner']);
  assert.equal(s.formats['3,1'], 'yyyy-mm-dd');
  assert.equal(s.formats['4,2'], 'h:mm:ss');

  const again = call(req);
  assert.equal(again.duplicate, true);
  assert.equal(s.getLastRow(), 4);
  assert.equal(sheet('Snacks').data[4][3], 25); // not taken twice
});

test('a sale uses the row the app sends, finds moved rows, and skips blank stock', () => {
  const { call, sheet } = load();
  const snacks = sheet('Snacks').data;
  snacks[6][3] = '';
  const res = call({ action: 'recordSale', saleId: 'SMX0ABCDEF19', date: '2026-11-28', time: '10:00:00', cash: 200, items: [
    { product: 'Rebisco Crackers', brand: 'Rebisco', size: 'Per piece (pack of 10)', qty: 3, price: 8, category: 'Snacks', row: 8 },
    { product: 'Choco Mucho Dark', brand: 'Choco Mucho', size: 'Per piece (pack of 10)', qty: 1, price: 12, category: 'Snacks', row: 9 },
    { product: 'Rebisco Crackers', brand: 'Rebisco', size: 'Pack of 10', qty: 1, price: 78, category: 'Snacks', row: 7 },
    { product: 'Unknown', brand: '', size: '', qty: 1, price: 1 },
  ] });
  assert.equal(res.ok, true, res.message);
  assert.equal(snacks[7][3], 17);
  assert.equal(snacks[5][3], 19); // row 9 is another product, so it was looked up
  assert.equal(snacks[6][3], '');
});

test('recordSale rejects cash below total', () => {
  const { call } = load();
  const res = call({ action: 'recordSale', saleId: 'SMX0ABCDEF13', date: '2026-11-28', time: '10:00:00', cash: 5,
    items: [{ product: 'Oreo Chocolate', brand: 'Oreo', size: 'x', qty: 1, price: 10 }] });
  assert.equal(res.error, 'BAD_REQUEST');
});

test('recordGcash computes drawer and wallet', () => {
  const { call, sheet } = load();
  const res = call({ action: 'recordGcash', txnId: 'GMX0ABCDEF12', date: '2026-11-28', time: '09:00:00',
    type: 'Cash-out', amount: 1300, fee: 15, feePaid: 'Deducted', refNo: '1047556081877' });
  assert.equal(res.ok, true, res.message);
  const row = sheet('GCash').data[1];
  assert.deepEqual(row.slice(2, 13), ['GMX0ABCDEF12', 'Cash-out', 1300, 15, 'Deducted', -1285, 1300, '1047556081877', '', 'Scanner', '']);
  assert.equal(sheet('GCash').formats['2,10'], '@');

  const inPerson = call({ action: 'recordGcash', txnId: 'GMX0ABCDEF14', date: '2026-11-28', time: '09:00:00',
    type: 'Cash-out', amount: 500, fee: 5, feePaid: 'Cash, on top' });
  assert.equal(inPerson.ok, true, inPerson.message);
  assert.deepEqual(sheet('GCash').data.find((r) => r[2] === 'GMX0ABCDEF14').slice(3, 9), ['Cash-out', 500, 5, 'Cash, on top', -495, 500]);

  const bad = call({ action: 'recordGcash', txnId: 'GMX0ABCDEF13', date: '2026-11-28', time: '09:00:00',
    type: 'Cash-in', amount: 100, fee: 5, feePaid: 'Deducted' });
  assert.equal(bad.error, 'BAD_REQUEST');
});

test('linkBarcode appends to the cell and detects conflicts', () => {
  const { call, sheet } = load();
  const target = { action: 'linkBarcode', category: 'Snacks', row: 6, product: 'Choco Mucho Dark', brand: 'Choco Mucho', size: 'Per piece (pack of 10)' };

  const ok = call({ ...target, barcode: '4800092661167' });
  assert.equal(ok.ok, true, ok.message);
  assert.equal(sheet('Snacks').data[5][10], '4800092661167');
  assert.equal(sheet('Snacks').formats['6,11'], '@');

  const conflict = call({ ...target, barcode: '8992760223022' });
  assert.equal(conflict.error, 'BARCODE_IN_USE');
  assert.equal(conflict.conflicts[0].product, 'Oreo Chocolate');

  const forced = call({ ...target, barcode: '8992760223022', force: true });
  assert.deepEqual(forced.barcodes, ['4800092661167', '8992760223022']);
  assert.equal(sheet('Snacks').data[5][10], '4800092661167, 8992760223022');
});

test('linkBarcode only counts the whole code, in the Barcode column, as a conflict', () => {
  const { call, sheet } = load();
  const target = { action: 'linkBarcode', category: 'Snacks', row: 6, product: 'Choco Mucho Dark', brand: 'Choco Mucho', size: 'Per piece (pack of 10)' };
  sheet('Snacks').data[4][9] = '7777777';                // a note
  sheet('Sales').data[1][3] = '7777777';                 // another tab
  sheet('Snacks').data[6][10] = '17777777';              // part of a longer code
  assert.equal(call({ ...target, barcode: '7777777' }).ok, true);
  const shared = call({ ...target, barcode: '4806510050513' }); // second code in its cell
  assert.deepEqual(shared.conflicts.map((p) => [p.category, p.row]), [['Snacks', 9]]);
});

test('linkBarcode sent twice is linked once', () => {
  const { call, sheet } = load();
  const req = { action: 'linkBarcode', category: 'Snacks', row: 6, product: 'Choco Mucho Dark', brand: 'Choco Mucho',
    size: 'Per piece (pack of 10)', barcode: '4800092661167' };
  call(req);
  assert.equal(call(req).alreadyLinked, true);
  assert.equal(sheet('Snacks').data[5][10], '4800092661167');
});

test('linkBarcode finds the product when its row moved', () => {
  const { call, sheet } = load();
  const res = call({ action: 'linkBarcode', category: 'Snacks', row: 99, product: 'Choco Mucho Dark',
    brand: 'Choco Mucho', size: 'Per piece (pack of 10)', barcode: '111' });
  assert.equal(res.row, 6);
  assert.equal(sheet('Snacks').data[5][10], '111');
});

const terminalSale = (id, price) => ({ action: 'recordTerminalSale', saleId: id, date: '2026-11-30', time: '10:00:00', charged: price + 3,
  refNo: '00123', items: [{ product: 'Oreo Chocolate', brand: 'Oreo', size: '26.25g (pack of 9)', qty: 1, price }] });

test('terminal sale writes the sale and what the holder owes, once, with no fee income', () => {
  const { call, sheet } = load();
  const res = call(terminalSale('SMX0ABCDEF12', 65));
  assert.equal(res.ok, true, res.message);
  assert.deepEqual(sheet('Sales').data[2].slice(9, 13), [65, '', '', 'Scanner']);
  assert.deepEqual(sheet('GCash').data[1].slice(2), ['GMX0ABCDEF12', 'Terminal', 65, 0, 'Terminal, on top', 0, 65, '00123', '', 'Scanner',
    'Sale SMX0ABCDEF12, charged 68, GCash fee 3']);
  assert.equal(call(terminalSale('SMX0ABCDEF12', 65)).duplicate, true);
  sheet('GCash').data.pop(); // first attempt died between the two tabs
  assert.equal(call(terminalSale('SMX0ABCDEF12', 65)).duplicate, false);
  assert.equal(sheet('Sales').getLastRow(), 3);
  assert.equal(sheet('GCash').getLastRow(), 2);
  assert.equal(sheet('Snacks').data[4][3], 26); // one Oreo, taken once
  assert.equal(call({ ...terminalSale('SMX0ABCDEF13', 65), charged: 60 }).error, 'BAD_REQUEST');
});

const gcashRow = (id, type, wallet) => [46354, 0.5, id, type, Math.abs(wallet), 5, '', 0, wallet, '', '', 'Phone', ''];

test('settlement lists unpaid items; tagged payments hit their item, others the oldest', () => {
  const { call, sheet } = load();
  sheet('GCash').data.push(gcashRow('GMX00000OUT', 'Cash-out', 800), gcashRow('GMX000000IN', 'Cash-in', -500), gcashRow('GMX000TERM', 'Terminal', 65));
  sheet('GCash Settlement').data.push([46354, 'Holder paid store', 300, 'GMX00000OUT'], [46354, 'Holder paid store', 500, ''],
    [46354, 'Holder paid store', 300, 'from dad']);
  const s = call({ action: 'settlement' });
  assert.equal(s.balance, 2500 + 800 - 500 + 65 - 1100);
  assert.equal(s.other, 0);
  assert.deepEqual(s.items.map((i) => [i.id, i.remaining, i.direction]), [['EARLIER', 1700, 'Holder paid store'],
    ['GMX00000OUT', 500, 'Holder paid store'], ['GMX000000IN', 500, 'Store paid holder'], ['GMX000TERM', 65, 'Holder paid store']]);
  assert.equal(s.items[1].date, '2026-11-28');
});

test('recordSettlement: partial, both directions, idempotent, never over the unpaid amount', () => {
  const { call, sheet } = load();
  sheet('GCash').data.push(gcashRow('GMX00000OUT', 'Cash-out', 800), gcashRow('GMX000000IN', 'Cash-in', -500));
  const req = { action: 'recordSettlement', settlementId: 'PMX0ABCDEF12', date: '2026-12-03', lines: [
    { id: 'GMX00000OUT', direction: 'Holder paid store', amount: 600 }, { id: 'GMX000000IN', direction: 'Store paid holder', amount: 500 }] };
  assert.equal(call(req).ok, true);
  assert.equal(call(req).duplicate, true);
  assert.deepEqual(sheet('GCash Settlement').data.slice(17), [[46359, 'Holder paid store', 600, 'GMX00000OUT PMX0ABCDEF12'],
    [46359, 'Store paid holder', 500, 'GMX000000IN PMX0ABCDEF12']]);
  const s = call({ action: 'settlement' });
  assert.deepEqual(s.items.map((i) => [i.id, i.remaining]), [['EARLIER', 2500], ['GMX00000OUT', 200]]);
  assert.equal(s.balance, 2700);
  const over = call({ ...req, settlementId: 'PMX0ABCDEF13', lines: [{ id: 'GMX00000OUT', direction: 'Holder paid store', amount: 201 }] });
  assert.equal(over.error, 'CHANGED');
  assert.equal(sheet('GCash Settlement').getLastRow(), 19);
});

test('paying more than one item is worth pays the oldest next, and leftovers show as other', () => {
  const { call, sheet } = load();
  sheet('GCash Settlement').data.push([46354, 'Holder paid store', 2600, '']);
  const s = call({ action: 'settlement' });
  assert.deepEqual([s.balance, s.other, s.items.length], [-100, -100, 0]);
});

test('recordLoad writes the Load tab, checks the charge, and loads count in the settlement', () => {
  const { call, sheet } = load();
  const loadTx = (id, amount, charge, gcashFee, date = '2026-11-28') => call({ action: 'recordLoad', loadId: id, date, time: '09:00:00',
    amount, charge, gcashFee, customerNo: '09171234567' });
  assert.equal(loadTx('LMX0ABCDEF15', 50, 5, 1).ok, true);
  assert.deepEqual(sheet('Load').data[1].slice(2), ['LMX0ABCDEF15', 50, 5, 1, 4, 55, -51, '09171234567', 'Scanner', '']);
  assert.equal(sheet('Load').formats['2,10'], '@');
  assert.equal(loadTx('LMX0ABCDEF15', 50, 5, 1).duplicate, true);
  assert.equal(loadTx('LMX0ABCDEF16', 99, 7, 0).ok, true);
  assert.deepEqual(sheet('Load').data[2].slice(3, 9), [99, 7, 0, 7, 106, -99]);
  assert.equal(loadTx('LMX0ABCDEF17', 100, 10, 0, '2026-11-27').ok, true);
  assert.equal(loadTx('LMX0ABCDEF18', 100, 5, 1).error, 'BAD_REQUEST');
  assert.equal(loadTx('LMX0ABCDEF19', 20, 5, 2).error, 'BAD_REQUEST');
  assert.equal(call({ action: 'recordGcash', txnId: 'GMX0ABCDEF20', date: '2026-11-28', time: '09:00:00',
    type: 'Load', amount: 50, fee: 5, feePaid: 'Cash, on top' }).error, 'BAD_REQUEST');

  const res = call({ action: 'settlement' });
  assert.equal(res.ok, true, res.message);
  assert.equal(res.balance, 2500 - 51 - 99 - 100);
  assert.deepEqual(res.items.map((i) => [i.id, i.type, i.direction, i.amount]), [
    ['EARLIER', 'Earlier balance', 'Holder paid store', 2500],
    ['LMX0ABCDEF17', 'Load', 'Store paid holder', 100],
    ['LMX0ABCDEF15', 'Load', 'Store paid holder', 51],
    ['LMX0ABCDEF16', 'Load', 'Store paid holder', 99],
  ]);
});
