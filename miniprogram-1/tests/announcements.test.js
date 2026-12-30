const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const settle = () => new Promise(resolve => setImmediate(resolve));
function loadPage(path, api) {
  let page;
  vm.runInNewContext(fs.readFileSync(require.resolve(path), 'utf8'), {
    require: () => api, Page: value => { page = value; }, getApp: () => ({ globalData: {} }),
    wx: {}, console
  });
  page.setData = values => Object.assign(page.data, values);
  return page;
}
test('home ignores an older response and hides failed announcements', async () => {
  const pending = [];
  const page = loadPage('../pages/daily-challenge/daily-challenge.js', {
    list: () => new Promise((resolve, reject) => pending.push({ resolve, reject }))
  });
  page.loadAnnouncements(); page.loadAnnouncements();
  pending[1].resolve({ list: [{ id: 2 }], total: 1 }); await settle();
  pending[0].resolve({ list: [{ id: 1 }], total: 1 }); await settle();
  assert.equal(page.data.announcements[0].id, 2);
  page.loadAnnouncements(); pending[2].reject(new Error('offline')); await settle();
  assert.equal(page.data.announcements.length, 0);
});
test('pagination deduplicates, retries the failed page, and refreshes from page one', async () => {
  const calls = [];
  let failure = true;
  const page = loadPage('../pages/announcements/announcements.js', { list: async n => {
    calls.push(n);
    if (n === 2 && failure) { failure = false; throw new Error('offline'); }
    return { list: n === 1 ? [{ id: 1 }, { id: 2 }] : [{ id: 2 }, { id: 3 }], hasMore: n === 1 };
  } });
  await page.load(true); await page.load(false);
  assert.equal(page.data.page, 1); assert.equal(page.data.error, true);
  await page.load(false);
  assert.equal(page.data.items.map(x => x.id).join(','), '1,2,3');
  await page.load(true);
  assert.equal(page.data.items.length, 2);
  assert.deepEqual(calls, [1, 2, 2, 1]);
});
test('detail clears previously shown content when announcement is withdrawn', async () => {
  let removed = false;
  const page = loadPage('../pages/announcement-detail/announcement-detail.js', {
    detail: async () => { if (removed) throw { statusCode: 404 }; return { id: 1, content: '公告' }; }
  });
  page.onLoad({ id: '1' }); await page.load();
  assert.equal(page.data.announcement.content, '公告');
  removed = true; await page.load();
  assert.equal(page.data.announcement, null); assert.equal(page.data.missing, true);
});
test('detail rejects invalid IDs and ignores a response after leaving', async () => {
  let resolve, calls = 0;
  const page = loadPage('../pages/announcement-detail/announcement-detail.js', {
    detail: () => { calls++; return new Promise(done => { resolve = done; }); }
  });
  page.onLoad({ id: '../1' }); await page.load(); assert.equal(calls, 0);
  page.onLoad({ id: '1' }); page.load(); page.onHide();
  resolve({ content: 'late' }); await settle(); assert.equal(page.data.announcement, null);
});
test('silent HTTP errors never toast, ordinary requests keep existing behavior', async () => {
  let options, toasts = 0;
  const context = { module: { exports: {} }, console: { log() {}, error() {} }, wx: {
    getStorageSync: () => '', request: o => { options = o; }, showToast: () => { toasts++; }
  } };
  vm.runInNewContext(fs.readFileSync(require.resolve('../utils/http.js'), 'utf8'), context);
  const http = context.module.exports;
  const failed = http.request('/announcements', { silent: true });
  const checked = assert.rejects(failed); options.fail({ errMsg: 'offline' }); await checked;
  assert.equal(toasts, 0);
  const ordinary = http.get('/questions/daily');
  const checkedOrdinary = assert.rejects(ordinary); options.fail({ errMsg: 'offline' }); await checkedOrdinary;
  assert.equal(toasts, 1);
});
test('returning from detail preserves loaded list pages and avoids resetting reading position', async () => {
  const calls = [];
  const page = loadPage('../pages/announcements/announcements.js', {
    list: async n => { calls.push(n); return { list: [{ id: n }], hasMore: n < 3 }; }
  });
  page.onShow(); await settle();
  await page.load(false);
  page.onHide(); page.onShow(); await settle();
  assert.equal(page.data.page, 2);
  assert.equal(page.data.items.map(x => x.id).join(','), '1,2');
  assert.deepEqual(calls, [1, 2]);
});
test('home retains its card during refresh but removes it on failure', async () => {
  let reject;
  const page = loadPage('../pages/daily-challenge/daily-challenge.js', {
    list: () => new Promise((_, fail) => { reject = fail; })
  });
  page.setData({ announcements: [{ id: 1 }], announcementTotal: 1 });
  const pending = page.loadAnnouncements();
  assert.equal(page.data.announcements.length, 1);
  reject(new Error('offline')); await pending;
  assert.equal(page.data.announcements.length, 0);
});
