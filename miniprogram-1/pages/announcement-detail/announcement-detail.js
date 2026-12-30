const announcements = require('../../utils/announcements.js');
Page({
  data: { announcement: null, loading: false, error: '', missing: false,
    others: [], otherLoading: false, otherError: false, otherPage: 0, otherHasMore: false },
  onLoad(options) { this.announcementId = options.id || ''; },
  onShow() { this.load(); },
  onReachBottom() { if (this.data.otherHasMore && !this.data.otherError) this.loadOthers(); },
  onHide() { this.cancel(); },
  onUnload() { this.cancel(); },
  cancel() {
    this.requestId = (this.requestId || 0) + 1;
    this.setData({ loading: false, otherLoading: false });
  },
  load() {
    const request = this.requestId = (this.requestId || 0) + 1;
    this.setData({ announcement: null, loading: true, error: '', missing: false,
      others: [], otherLoading: false, otherError: false, otherPage: 0, otherHasMore: true });
    if (!/^[1-9][0-9]*$/.test(this.announcementId)) {
      this.setData({ loading: false, missing: true, error: '公告已下线或不存在' });
      return Promise.resolve();
    }
    return announcements.detail(this.announcementId).then(announcement => {
      if (request !== this.requestId) return;
      this.setData({ announcement, loading: false });
      return this.loadOthers();
    }).catch(error => {
      if (request !== this.requestId) return;
      const missing = error.code === 404 || error.statusCode === 404;
      this.setData({ missing, error: missing ? '公告已下线或不存在' : '公告暂未加载，请重试' });
    }).finally(() => {
      if (request === this.requestId) this.setData({ loading: false });
    });
  },
  loadOthers() {
    if (!this.data.announcement || this.data.otherLoading || !this.data.otherHasMore) return Promise.resolve();
    const request = this.requestId;
    const page = this.data.otherPage + 1;
    this.setData({ otherLoading: true, otherError: false });
    return announcements.feed(page, 5, this.announcementId).then(result => {
      if (request !== this.requestId) return;
      const items = this.data.others.slice();
      const ids = new Set(items.map(item => String(item.id)));
      ids.add(String(this.announcementId));
      result.list.forEach(item => {
        if (!ids.has(String(item.id))) { items.push(item); ids.add(String(item.id)); }
      });
      this.setData({ others: items, otherPage: page, otherHasMore: result.hasMore });
    }).catch(() => {
      if (request === this.requestId) this.setData({ otherError: true });
    }).finally(() => {
      if (request === this.requestId) this.setData({ otherLoading: false });
    });
  },
  back() {
    if (getCurrentPages().length > 1) wx.navigateBack();
    else wx.switchTab({ url: '/pages/daily-challenge/daily-challenge' });
  }
});
