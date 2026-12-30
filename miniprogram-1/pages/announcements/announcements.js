const announcements = require('../../utils/announcements.js');
Page({
  data: { items: [], loading: false, error: false, hasMore: false, page: 0 },
  onShow() {
    // Keep loaded pages when returning from detail; pull-down refresh fetches the latest order.
    if (this.data.page === 0) return this.load(true);
  },
  onHide() { this.requestId = (this.requestId || 0) + 1; this.setData({ loading: false }); },
  onUnload() { this.requestId = (this.requestId || 0) + 1; },
  onPullDownRefresh() { return this.load(true).finally(() => wx.stopPullDownRefresh()); },
  onReachBottom() { if (this.data.hasMore && !this.data.error) this.load(false); },
  retry() { this.load(this.data.page === 0); },
  openAnnouncement: announcements.open,
  load(reset) {
    if (!reset && (this.data.loading || !this.data.hasMore)) return Promise.resolve();
    const request = this.requestId = (this.requestId || 0) + 1;
    const page = reset ? 1 : this.data.page + 1;
    this.setData(Object.assign({ loading: true, error: false }, reset ? { items: [], page: 0, hasMore: false } : {}));
    return announcements.list(page, 10).then(result => {
      if (request !== this.requestId) return;
      const items = reset ? [] : this.data.items.slice();
      const ids = new Set(items.map(item => item.id));
      result.list.forEach(item => { if (!ids.has(item.id)) { items.push(item); ids.add(item.id); } });
      this.setData({ items, page, hasMore: result.hasMore });
    }).catch(() => {
      if (request === this.requestId) this.setData({ error: true });
    }).finally(() => {
      if (request === this.requestId) this.setData({ loading: false });
    });
  }
});
