const http = require('./http.js');

function format(item) {
  return Object.assign({}, item, { displayDate: (item.publishAt || '').slice(0, 10).replace(/-/g, '.') });
}
module.exports = {
  home() {
    return http.request('/announcements/home', { silent: true }).then(item => item ? format(item) : null);
  },
  feed(page, pageSize, excludeId) {
    return http.request('/announcements/feed', { data: { page, pageSize, excludeId }, silent: true })
      .then(result => Object.assign({}, result, { list: (result.list || []).map(format) }));
  },
  list(page, pageSize) {
    return http.request('/announcements', { data: { page, pageSize }, silent: true })
      .then(result => Object.assign({}, result, { list: (result.list || []).map(format) }));
  },
  detail(id) {
    return http.request('/announcements/' + encodeURIComponent(id), { silent: true }).then(format);
  },
  open(event) {
    wx.navigateTo({ url: '/pages/announcement-detail/announcement-detail?id=' + encodeURIComponent(event.currentTarget.dataset.id) });
  }
};
