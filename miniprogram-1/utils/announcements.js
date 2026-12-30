const http = require('./http.js');

function format(item) {
  return Object.assign({}, item, { displayDate: (item.publishAt || '').slice(0, 10).replace(/-/g, '.') });
}
module.exports = {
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
