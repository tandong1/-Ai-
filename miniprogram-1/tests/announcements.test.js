const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const settle = () => new Promise(resolve => setImmediate(resolve));
function loadPage(path, api) {
  let page;
  vm.runInNewContext(fs.readFileSync(require.resolve(path), 'utf8'), {
    require: () => Object.assign({ feed: async () => ({ list: [], hasMore: false }) }, api), Page: value => { page = value; }, getApp: () => ({ globalData: {} }),
    wx: {}, console
  });
  page.setData = values => Object.assign(page.data, values);
  return page;
}
test('home ignores an older response and hides failed announcements', async () => {
  const pending = [];
  const page = loadPage('../pages/daily-challenge/daily-challenge.js', {
    home: () => new Promise((resolve, reject) => pending.push({ resolve, reject }))
  });
  page.loadAnnouncements(); page.loadAnnouncements();
  pending[1].resolve({ id: 2 }); await settle();
  pending[0].resolve({ id: 1 }); await settle();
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
    home: () => new Promise((_, fail) => { reject = fail; })
  });
  page.setData({ announcements: [{ id: 1 }], announcementTotal: 1 });
  const pending = page.loadAnnouncements();
  assert.equal(page.data.announcements.length, 1);
  reject(new Error('offline')); await pending;
  assert.equal(page.data.announcements.length, 0);
});

test('home renders exactly one selected announcement and hides an empty selection', async () => {
  let selected = { id: 8 };
  const page = loadPage('../pages/daily-challenge/daily-challenge.js', { home: async () => selected });
  await page.loadAnnouncements();
  assert.equal(page.data.announcements.length, 1);
  assert.equal(page.data.announcements[0].id, 8);
  selected = null; await page.loadAnnouncements();
  assert.equal(page.data.announcements.length, 0);
});
test('detail appends full content in server order, excludes current item and retries pages', async () => {
  const calls = [];
  let fail = true;
  const page = loadPage('../pages/announcement-detail/announcement-detail.js', {
    detail: async () => ({ id: 7, content: '当前正文' }),
    feed: async (n, size, exclude) => {
      calls.push([n, size, exclude]);
      if (n === 2 && fail) { fail = false; throw new Error('offline'); }
      return n === 1 ? { list: [{ id: 2, content: '置顶正文' }, { id: 3, content: '其他正文' }], hasMore: true }
        : { list: [{ id: 3 }, { id: 7 }, { id: 4, content: '最后正文' }], hasMore: false };
    }
  });
  page.onLoad({ id: '7' }); await page.load();
  assert.equal(page.data.others[0].content, '置顶正文');
  await page.loadOthers();
  assert.equal(page.data.announcement.content, '当前正文');
  assert.equal(page.data.otherPage, 1); assert.equal(page.data.otherError, true);
  await page.loadOthers();
  assert.equal(page.data.others.map(x => x.id).join(','), '2,3,4');
  assert.equal(page.data.otherHasMore, false);
  assert.deepEqual(calls, [[1, 5, '7'], [2, 5, '7'], [2, 5, '7']]);
});
test('late other-announcement requests do not repopulate a refreshed detail page', async () => {
  let resolve;
  const page = loadPage('../pages/announcement-detail/announcement-detail.js', {
    detail: async () => ({ id: 1 }), feed: () => new Promise(done => { resolve = done; })
  });
  page.onLoad({ id: '1' }); const request = page.load(); await settle();
  page.onHide(); resolve({ list: [{ id: 2, content: 'late' }], hasMore: false }); await request;
  assert.equal(page.data.others.length, 0);
});
