const announcements = require('../../utils/announcements.js');
Page({
  data: { announcement: null, loading: false, error: '', missing: false },
  onLoad(options) { this.announcementId = options.id || ''; },
  onShow() { this.load(); },
  onHide() { this.cancel(); },
  onUnload() { this.cancel(); },
  cancel() {
    this.requestId = (this.requestId || 0) + 1;
    this.setData({ loading: false });
  },
  load() {
    const request = this.requestId = (this.requestId || 0) + 1;
    this.setData({ announcement: null, loading: true, error: '', missing: false });
    if (!/^[1-9][0-9]*$/.test(this.announcementId)) {
      this.setData({ loading: false, missing: true, error: '公告已下线或不存在' });
      return Promise.resolve();
    }
    return announcements.detail(this.announcementId).then(announcement => {
      if (request === this.requestId) this.setData({ announcement });
    }).catch(error => {
      if (request !== this.requestId) return;
      const missing = error.code === 404 || error.statusCode === 404;
      this.setData({ missing, error: missing ? '公告已下线或不存在' : '公告暂未加载，请重试' });
    }).finally(() => {
      if (request === this.requestId) this.setData({ loading: false });
    });
  },
  back() {
    if (getCurrentPages().length > 1) wx.navigateBack();
    else wx.switchTab({ url: '/pages/daily-challenge/daily-challenge' });
  }
});
