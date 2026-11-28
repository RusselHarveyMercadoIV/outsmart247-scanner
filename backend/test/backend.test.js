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
  ];
  const ss = {
    getName: () => 'Convenience Store Price List',
    getSpreadsheetTimeZone: () => 'Asia/Manila',
    getSheets: () => sheets,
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

test('linkBarcode finds the product when its row moved', () => {
  const { call, sheet } = load();
  const res = call({ action: 'linkBarcode', category: 'Snacks', row: 99, product: 'Choco Mucho Dark',
    brand: 'Choco Mucho', size: 'Per piece (pack of 10)', barcode: '111' });
  assert.equal(res.row, 6);
  assert.equal(sheet('Snacks').data[5][10], '111');
});
