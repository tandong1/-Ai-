const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

test('exchange records show shipping and refund states from the server', async () => {
  let page;
  const rows = ['pending', 'shipped', 'cancelled', 'completed'].map((status, id) => ({
    id, status, time: '2026-12-31T12:00:00', points: 10
  }));
  vm.runInNewContext(fs.readFileSync(require.resolve('../pages/exchange-records/exchange-records.js'), 'utf8'), {
    Page: value => { page = value; },
    require: () => ({ get: () => Promise.resolve(rows) })
  });
  page.setData = data => Object.assign(page.data, data);
  page.loadRecords();
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(Array.from(page.data.records, row => row.statusText),
    ['待发货', '已发货', '已退款', '已完成']);
  assert.deepEqual(Array.from(page.data.records, row => row.statusClass),
    ['pending', 'shipped', 'cancelled', 'completed']);
});
