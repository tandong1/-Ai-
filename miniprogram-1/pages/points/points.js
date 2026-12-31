const app = getApp();
const http = require('../../utils/http.js');
const RECENT_RECORDS_LIMIT = 5;

Page({
  data: {
    currentUser: {},
    totalPoints: 0,
    levelInfo: {},
    levelProgress: 0,
    achievements: [],
    unlockedCount: 0,
    pointsHistory: [],
    recordsLoading: false,
    recordsLoaded: false,
    recordsError: false,

    // 等级配置
    levels: [
      { min: 0, max: 49, name: '初学者', icon: '🌱', desc: '刚刚开始的小萌新' },
      { min: 50, max: 149, name: '学习者', icon: '📚', desc: '正在努力学习中' },
      { min: 150, max: 299, name: '进步者', icon: '⭐', desc: '进步很快呢' },
      { min: 300, max: 499, name: '优秀者', icon: '🎯', desc: '已经很优秀了' },
      { min: 500, max: 999, name: '学霸', icon: '👑', desc: '名副其实的学霸' },
      { min: 1000, max: 9999, name: '学神', icon: '🏆', desc: '无所不能的学神' }
    ]
  },

  onShow() {
    this.loadData();
  },

  onPullDownRefresh() {
    this.loadData(true);
  },

  loadData(fromPullDown = false) {
    const currentUser = app.globalData.currentUser || { name: '小朋友', avatar: '' };
    const totalPoints = app.globalData.totalPoints || 0;

    // 计算等级
    const levelInfo = this.calculateLevel(totalPoints);
    const levelProgress = this.calculateProgress(totalPoints, levelInfo);

    this.setData({
      currentUser,
      totalPoints,
      levelInfo,
      levelProgress
    });

    this.loadAchievements();
    this.loadPointsHistory().then(() => {
      if (fromPullDown) wx.stopPullDownRefresh();
    });
  },

  loadPointsHistory() {
    const requestId = (this.recordsRequestId || 0) + 1;
    this.recordsRequestId = requestId;
    this.setData({ recordsLoading: true, recordsError: false });

    return http.get('/points/records', { page: 1, pageSize: RECENT_RECORDS_LIMIT })
      .then(result => {
        if (requestId !== this.recordsRequestId) return;
        const records = (result.list || []).slice(0, RECENT_RECORDS_LIMIT)
          .map(item => this.formatPointsRecord(item));
        const balance = Number(result.currentBalance) || 0;
        app.globalData.totalPoints = balance;
        if (app.globalData.currentUser) app.globalData.currentUser.totalPoints = balance;
        if (app.saveUserData) app.saveUserData();
        const levelInfo = this.calculateLevel(balance);
        this.setData({
          totalPoints: balance,
          levelInfo,
          levelProgress: this.calculateProgress(balance, levelInfo),
          pointsHistory: records,
          recordsLoading: false,
          recordsLoaded: true,
          recordsError: false
        });
      })
      .catch(err => {
        if (requestId !== this.recordsRequestId) return;
        console.error('加载积分明细失败:', err);
        this.setData({
          pointsHistory: [],
          recordsLoading: false,
          recordsLoaded: true,
          recordsError: true
        });
      });
  },

  formatPointsRecord(item) {
    const amount = Number(item.changeAmount) || 0;
    const sourceLabels = {
      daily_challenge: '完成科目挑战',
      bonus: '积分奖励',
      exchange: '兑换礼物',
      exchange_refund: '取消兑换退还积分'
    };
    const sourceIcons = {
      daily_challenge: '✅',
      bonus: '🎁',
      exchange: '🛍️',
      exchange_refund: '↩️'
    };
    return {
      id: item.id,
      icon: sourceIcons[item.sourceType] || '💰',
      title: item.description || sourceLabels[item.sourceType] || '积分变动',
      time: String(item.createdAt || '').replace('T', ' ').slice(0, 16),
      pointsText: amount > 0 ? `+${amount}` : String(amount),
      positive: amount >= 0,
      balanceAfter: item.balanceAfter
    };
  },

  loadAchievements() {
    const that = this;

    http.get('/users/achievements', {})
      .then(data => {
        const currentStreak = data.currentStreak || 0;

        const achievements = (data.achievements || []).map(item => ({
          ...item,
          // 解锁时间只取日期部分
          unlockedDate: item.unlockedAt ? item.unlockedAt.split('T')[0] : '',
          // 未解锁的连续类成就展示当前进度，给孩子一个够得着的目标感
          progressText: !item.unlocked && item.type.indexOf('streak_') === 0
            ? `已连续${currentStreak}天`
            : ''
        }));

        that.setData({
          achievements: achievements,
          unlockedCount: data.unlockedCount || 0
        });
      })
      .catch(err => {
        console.error('加载成就失败:', err);
        // 保留上一次的结果，不要把成就墙清空（孩子会以为成就丢了）
      });
  },

  switchUser() {
    wx.reLaunch({
      url: '/pages/user-select/user-select'
    });
  },

  goToShop() {
    wx.navigateTo({
      url: '/pages/shop/shop',
      fail(err) {
        console.error('打开礼物商城失败:', err);
        wx.showToast({ title: '商城暂时无法打开，请重试', icon: 'none' });
      }
    });
  },

  calculateLevel(points) {
    for (let level of this.data.levels) {
      if (points >= level.min && points <= level.max) {
        return {
          ...level,
          nextPoints: level.max + 1
        };
      }
    }
    return this.data.levels[this.data.levels.length - 1];
  },

  calculateProgress(points, levelInfo) {
    const range = levelInfo.max - levelInfo.min + 1;
    const current = points - levelInfo.min;
    return Math.min((current / range) * 100, 100);
  },

  retryPointsHistory() {
    return this.loadPointsHistory();
  }
});

