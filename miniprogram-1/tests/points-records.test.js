const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

function loadPage(responses, wx = {}) {
  let page;
  const app = { globalData: { currentUser: { id: 3, totalPoints: 0 }, totalPoints: 0 } };
  const calls = [];
  vm.runInNewContext(fs.readFileSync(require.resolve('../pages/points/points.js'), 'utf8'), {
    Page(value) { page = value; },
    getApp: () => app,
    require: () => ({ get: (url, params) => {
      calls.push({ url, params });
      return Promise.resolve(responses.shift());
    } }),
    wx,
    console: { error() {} }
  });
  page.setData = values => Object.assign(page.data, values);
  return { page, app, calls };
}

test('gift shop entry navigates to the registered shop page', () => {
  let destination;
  const { page } = loadPage([], { navigateTo(options) { destination = options.url; } });
  page.goToShop();
  assert.equal(destination, '/pages/shop/shop');
});

test('points page shows only recent earnings and spending with the real balance', async () => {
  const { page, app, calls } = loadPage([
    { currentBalance: 85, list: [
      { id: 3, changeAmount: 2, sourceType: 'bonus', description: '刮奖奖励',
        balanceAfter: 87, createdAt: '2026-12-30T11:00:00' },
      { id: 2, changeAmount: -20, sourceType: 'exchange', description: '兑换礼物',
        balanceAfter: 85, createdAt: '2026-12-30T10:00:00' },
      ...[3, 4, 5, 6].map(id => ({ id: id + 10, changeAmount: 1,
        sourceType: 'daily_challenge', balanceAfter: 85, createdAt: '2026-12-29T10:00:00' }))
    ], hasMore: true }
  ]);

  await page.loadPointsHistory();
  assert.equal(calls[0].url, '/points/records');
  assert.equal(calls[0].params.page, 1);
  assert.equal(calls[0].params.pageSize, 5);
  assert.equal(page.data.pointsHistory[0].pointsText, '+2');
  assert.equal(page.data.pointsHistory[1].pointsText, '-20');
  assert.equal(page.data.pointsHistory[1].positive, false);
  assert.equal(page.data.pointsHistory[1].balanceAfter, 85);
  assert.equal(page.data.totalPoints, 85);
  assert.equal(app.globalData.currentUser.totalPoints, 85);

  assert.equal(page.data.pointsHistory.length, 5);
  assert.equal(page.onReachBottom, undefined);
});

test('failed ledger request shows retry state rather than an empty ledger', async () => {
  const { page } = loadPage([
    Promise.reject(new Error('network')),
    { currentBalance: 10, list: [{ id: 9, changeAmount: 1, sourceType: 'daily_challenge',
      balanceAfter: 10, createdAt: '2026-12-30T12:00:00' }], hasMore: false }
  ]);
  await page.loadPointsHistory();
  assert.equal(page.data.recordsError, true);
  assert.equal(page.data.pointsHistory.length, 0);
  await page.retryPointsHistory();
  assert.equal(page.data.recordsError, false);
  assert.equal(page.data.pointsHistory[0].id, 9);
});
