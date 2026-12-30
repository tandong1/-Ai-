Component({
  properties: {
    images: { type: Array, value: [] },
    area: { type: String, value: 'question' },
    groupKey: { type: String, value: '' }
  },
  data: { items: [] },
  observers: {
    'images,groupKey': function(images) {
      this.setData({
        items: (Array.isArray(images) ? images : [])
          .filter(image => image && typeof image.url === 'string' && /^https:\/\//.test(image.url))
          .map(image => ({ ...image, displayUrl: image.url, failed: false }))
      });
    }
  },
  methods: {
    failed: function(e) {
      const index = e.currentTarget.dataset.index;
      this.setData({ [`items[${index}].failed`]: true });
    },
    retry: function(e) {
      const index = e.currentTarget.dataset.index;
      const item = this.data.items[index];
      if (!item) return;
      const joiner = item.url.indexOf('?') >= 0 ? '&' : '?';
      this.setData({
        [`items[${index}].displayUrl`]: item.url + joiner + 'retry=' + Date.now(),
        [`items[${index}].failed`]: false
      });
    },
    preview: function(e) {
      const index = e.currentTarget.dataset.index;
      const item = this.data.items[index];
      if (!item) return;
      const urls = this.data.items.map(image => image.url);
      wx.previewImage({
        current: item.url,
        urls: urls,
        fail: function() { wx.showToast({ title: '图片预览失败，请重试', icon: 'none' }); }
      });
    }
  }
});
