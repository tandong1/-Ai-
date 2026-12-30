const http = require('../../utils/http.js');
const app = getApp();
const { cleanChoiceOptions, shuffleChoiceOptions, originalAnswer, displayedCorrectAnswer } = require('../../utils/choice-options.js');

Page({
  data: {
    subject: '',
    subjectName: '',
    subjectIcon: '',
    subjectClass: '',
    questions: [],
    currentQuestion: 0,
    currentQuestionData: { questionImages: [], analysisImages: [] },
    totalQuestions: 0,
    answers: {},
    optionLabels: ['A', 'B', 'C', 'D'],
    currentAnswerLength: 0,
    progress: 0,

    // 答题状态
    attemptCount: {},  // 每题的尝试次数 {questionIndex: count}
    showAnalysis: false,  // 是否显示解析
    showCorrectAnswer: false,  // 是否显示正确答案
    currentFeedback: '',  // 当前反馈信息
    isCorrect: false,  // 当前题是否答对

    // 完成状态
    showResult: false,
    reviewMode: false,
    correctCount: 0,
    totalPoints: 0  // 以后端返回的实际奖励为准
  },

  onLoad: function(options) {
    const subject = options.subject || 'math';
    const subjectNames = {
      'math': '数学',
      'english': '英语',
      'chinese': '语文'
    };
    const subjectIcons = {
      'math': '📐',
      'english': '📚',
      'chinese': '📖'
    };

    this.setData({
      subject: subject,
      subjectName: subjectNames[subject] || '未知科目',
      subjectIcon: subjectIcons[subject] || '📝',
      subjectClass: subject
    });

    this.loadQuestions();
  },

  onHide: function() {
    // 页面隐藏时，通知首页刷新积分
    const pages = getCurrentPages();
    if (pages.length > 1) {
      const prevPage = pages[pages.length - 2];
      // 如果上一页是daily-challenge，刷新它的积分
      if (prevPage.route === 'pages/daily-challenge/daily-challenge') {
        prevPage.updatePoints && prevPage.updatePoints();
      }
    }
  },

  loadQuestions: function() {
    const that = this;

    wx.showLoading({
      title: '加载题目中...'
    });

    // 先尝试获取今日题目（未完成的）
    http.get('/questions/daily', { subject: this.data.subject })
      .then(data => {
        wx.hideLoading();
        that.loadUncompletedQuestions(data);
      })
      .catch(err => {
        console.log('获取未完成题目失败，尝试获取已完成题目:', err);

        // 如果获取未完成题目失败，尝试获取已完成题目
        http.get('/questions/daily/completed', { subject: this.data.subject })
          .then(data => {
            wx.hideLoading();
            that.loadCompletedQuestions(data);
          })
          .catch(err2 => {
            wx.hideLoading();
            console.error('加载题目失败:', err2);
            const notGenerated = err && typeof err.message === 'string'
              && err.message.includes('今日还没有生成题目');
            wx.showModal({
              title: '提示',
              content: notGenerated ? '今日题目尚未生成，请稍后再试' : '题目加载失败，请稍后重试',
              showCancel: false,
              success: function() {
                wx.navigateBack();
              }
            });
          });
      });
  },

  // 加载未完成的题目
  loadUncompletedQuestions: function(data) {
    const that = this;

    if (!data.questions || data.questions.length === 0) {
      wx.showModal({
        title: '提示',
        content: '今日题目尚未生成，请稍后再试',
        showCancel: false,
        success: function() {
          wx.navigateBack();
        }
      });
      return;
    }

    // 格式化题目数据
    const questions = data.questions.map(q => {
      let options = [];
      if (q.options) {
        if (typeof q.options === 'string') {
          try {
            options = JSON.parse(q.options);
          } catch (e) {
            console.error('解析options失败:', e, q.options);
            options = [];
          }
        } else if (Array.isArray(q.options)) {
          options = q.options;
        }
      }

      return {
        id: q.id,
        type: q.questionType,
        question: q.questionText,
        questionImages: Array.isArray(q.questionImages) ? q.questionImages : [],
        analysisImages: Array.isArray(q.analysisImages) ? q.analysisImages : [],
        options: cleanChoiceOptions(options),
        correctAnswer: q.correctAnswer,
        analysis: q.analysis || ((q.analysisImages || []).length ? '' : '暂无解析')
      };
    });

    that.setData({
      questions: questions,
      totalQuestions: questions.length,
      currentQuestionData: questions[0]
    });

    that.updateProgress();
  },

  // 加载已完成的题目（查看模式）
  loadCompletedQuestions: function(data) {
    const that = this;

    if (!data.questions || data.questions.length === 0) {
      wx.showModal({
        title: '提示',
        content: '暂无已完成题目',
        showCancel: false,
        success: function() {
          wx.navigateBack();
        }
      });
      return;
    }

    // 格式化已完成题目数据
    const questions = data.questions.map(q => {
      let options = [];
      if (q.options) {
        if (typeof q.options === 'string') {
          try {
            options = JSON.parse(q.options);
          } catch (e) {
            console.error('解析options失败:', e, q.options);
            options = [];
          }
        } else if (Array.isArray(q.options)) {
          options = q.options;
        }
      }

      return {
        id: q.questionId,
        type: q.questionType,
        question: q.questionText,
        questionImages: Array.isArray(q.questionImages) ? q.questionImages : [],
        analysisImages: Array.isArray(q.analysisImages) ? q.analysisImages : [],
        options: cleanChoiceOptions(options),
        correctAnswer: q.correctAnswer,
        analysis: q.analysis || ((q.analysisImages || []).length ? '' : '暂无解析'),
        userAnswer: q.userAnswer,
        isCorrect: q.isCorrect
      };
    });

    // 构建答案对象
    const answers = {};
    questions.forEach((q, index) => {
      if (q.type === 'choice') {
        // 将字母答案转换为索引
        const optionLabels = ['A', 'B', 'C', 'D'];
        answers[index] = optionLabels.indexOf(q.userAnswer);
      } else {
        answers[index] = q.userAnswer;
      }
    });

    that.setData({
      questions: questions,
      totalQuestions: questions.length,
      currentQuestionData: questions[0],
      answers: answers,
      totalPoints: data.pointsEarned === undefined ? 1 : data.pointsEarned,
      showResult: true, // 显示为已完成状态
      reviewMode: false,
      correctCount: questions.filter(q => q.isCorrect).length
    });

    that.updateProgress();
  },

  selectOption: function(e) {
    if (this.data.reviewMode) return;
    const index = e.currentTarget.dataset.index;
    const answers = this.data.answers;
    answers[this.data.currentQuestion] = index;

    this.setData({
      answers: answers
    });
  },

  onAnswerInput: function(e) {
    if (this.data.reviewMode) return;
    const answers = this.data.answers;
    answers[this.data.currentQuestion] = e.detail.value;

    this.setData({
      answers: answers,
      currentAnswerLength: e.detail.value.length
    });
  },

  // 提交当前题目的答案
  submitCurrentAnswer: function() {
    if (this.data.reviewMode) return;
    const currentIndex = this.data.currentQuestion;
    const userAnswer = this.data.answers[currentIndex];

    if (userAnswer === undefined || userAnswer === '') {
      wx.showToast({
        title: '请先作答',
        icon: 'none'
      });
      return;
    }

    const question = this.data.currentQuestionData;
    const attemptCount = this.data.attemptCount;
    const currentAttempt = attemptCount[currentIndex] || 0;

    // 获取用户答案（选择题转换为字母）
    let userAnswerValue;
    if (question.type === 'choice') {
      userAnswerValue = originalAnswer(question, userAnswer, this.data.optionLabels);
    } else {
      userAnswerValue = userAnswer;
    }

    // 判断是否正确（使用规范化后的答案比较）
    const isCorrect = this.normalizeAnswer(userAnswerValue) === this.normalizeAnswer(question.correctAnswer);

    console.log('答案比对:', {
      用户答案原始: userAnswerValue,
      用户答案规范: this.normalizeAnswer(userAnswerValue),
      正确答案原始: question.correctAnswer,
      正确答案规范: this.normalizeAnswer(question.correctAnswer),
      是否正确: isCorrect
    });

    if (isCorrect) {
      // 答对了
      this.setData({
        isCorrect: true,
        currentFeedback: '🎉 回答正确！',
        showAnalysis: true,
        showCorrectAnswer: false
      });

      // 更新正确题数
      this.setData({
        correctCount: this.data.correctCount + 1
      });

    } else {
      // 答错了
      attemptCount[currentIndex] = currentAttempt + 1;

      if (currentAttempt === 0) {
        // 第一次答错：显示解析
        this.setData({
          attemptCount: attemptCount,
          isCorrect: false,
          currentFeedback: '❌ 回答错误，请查看解析后再试一次',
          showAnalysis: true,
          showCorrectAnswer: false
        });
      } else {
        // 第二次答错：显示正确答案
        this.setData({
          attemptCount: attemptCount,
          isCorrect: false,
          currentFeedback: '❌ 再次答错，正确答案是：' + displayedCorrectAnswer(question, this.data.optionLabels),
          showAnalysis: true,
          showCorrectAnswer: true
        });
      }
    }
  },

  // 下一题
  nextQuestion: function() {
    if (this.data.reviewMode) {
      const next = this.data.currentQuestion + 1;
      if (next >= this.data.questions.length) this.setData({ showResult: true });
      else {
        this.setData({ currentQuestion: next, currentQuestionData: this.data.questions[next], showAnalysis: true, showCorrectAnswer: true });
        this.updateProgress();
      }
      return;
    }
    const currentIndex = this.data.currentQuestion;
    const attemptCount = this.data.attemptCount[currentIndex] || 0;
    const isCorrect = this.data.isCorrect;

    // 必须答对或者尝试了2次才能下一题
    if (!isCorrect && attemptCount < 2) {
      wx.showToast({
        title: '请再次尝试作答',
        icon: 'none'
      });
      return;
    }

    // 重置当前题状态
    this.setData({
      showAnalysis: false,
      showCorrectAnswer: false,
      currentFeedback: '',
      isCorrect: false
    });

    if (currentIndex < this.data.questions.length - 1) {
      const nextIndex = currentIndex + 1;
      this.setData({
        currentQuestion: nextIndex,
        currentQuestionData: this.data.questions[nextIndex]
      });
      this.updateProgress();
    } else {
      // 最后一题，提交所有答案
      this.finishChallenge();
    }
  },

  prevQuestion: function() {
    if (this.data.reviewMode) {
      if (this.data.currentQuestion > 0) {
        const previous = this.data.currentQuestion - 1;
        this.setData({ currentQuestion: previous, currentQuestionData: this.data.questions[previous], showAnalysis: true, showCorrectAnswer: true });
        this.updateProgress();
      }
      return;
    }
    if (this.data.currentQuestion > 0) {
      const prevIndex = this.data.currentQuestion - 1;

      // 重置状态
      this.setData({
        currentQuestion: prevIndex,
        currentQuestionData: this.data.questions[prevIndex],
        showAnalysis: false,
        showCorrectAnswer: false,
        currentFeedback: '',
        isCorrect: false
      });
      this.updateProgress();
    }
  },

  updateProgress: function() {
    const progress = ((this.data.currentQuestion + 1) / this.data.totalQuestions) * 100;
    this.setData({
      progress: progress
    });
  },

  // 完成挑战
  finishChallenge: function() {
    if (this.data.reviewMode) return;
    const that = this;
    const answers = [];
    const optionMap = ['A', 'B', 'C', 'D'];

    console.log('=== 开始提交答案 ===');

    // 构建答案数组
    this.data.questions.forEach((question, index) => {
      const userAnswer = this.data.answers[index];
      if (userAnswer !== undefined) {
        const answerValue = question.type === 'choice' ? originalAnswer(question, userAnswer, optionMap) : userAnswer;
        const attemptCount = this.data.attemptCount[index] || 0;
        const isCorrect = answerValue === question.correctAnswer;

        answers.push({
          questionId: question.id,
          userAnswer: answerValue,
          isCorrect: isCorrect,
          attemptCount: attemptCount + 1
        });
      }
    });

    console.log('提交的答案数据:', answers);

    wx.showLoading({
      title: '提交中...'
    });

    // 提交答案到后端
    http.post('/questions/submit', {
      subject: this.data.subject,
      answers: answers
    })
      .then(data => {
        console.log('=== 收到后端响应 ===');
        wx.hideLoading();

        // 先落完成状态：放在最前面，避免后续任何逻辑异常导致漏写
        const progressKey = that.getProgressKey();
        const progress = wx.getStorageSync(progressKey) || {};
        progress[that.data.subject] = true;
        wx.setStorageSync(progressKey, progress);

        console.log('保存进度:', {
          progressKey: progressKey,
          subject: that.data.subject,
          progress: progress
        });

        // ========== 调试日志开始 ==========
        console.log('=== 提交答案完整响应 ===');
        console.log('完整data:', JSON.stringify(data, null, 2));
        console.log('data.details:', data.details);

        if (data.details && data.details.length > 0) {
          console.log('第一题详情:');
          console.log('  - questionId:', data.details[0].questionId);
          console.log('  - questionText:', data.details[0].questionText);
          console.log('  - userAnswer:', data.details[0].userAnswer);
          console.log('  - correctAnswer:', data.details[0].correctAnswer);
          console.log('  - isCorrect:', data.details[0].isCorrect);
          console.log('  - analysis:', data.details[0].analysis);
          console.log('  - attemptCount:', data.details[0].attemptCount);
          console.log('  - pointsEarned:', data.details[0].pointsEarned);

          console.log('所有题目的正确答案和解析:');
          data.details.forEach((detail, index) => {
            console.log(`题目${index + 1}:`, {
              correctAnswer: detail.correctAnswer,
              analysis: detail.analysis
            });
          });
        } else {
          console.log('警告: data.details 为空或不存在');
        }
        // ========== 调试日志结束 ==========

        // 【关键修复】用后端返回的完整数据更新前端题目信息
        if (data.details && data.details.length > 0) {
          const updatedQuestions = that.data.questions.map((q, index) => {
            const detail = data.details.find(d => d.questionId === q.id);
            if (detail) {
              return {
                ...q,
                correctAnswer: detail.correctAnswer,
                analysis: detail.analysis || ((detail.analysisImages || []).length ? '' : '暂无解析'),
                questionImages: Array.isArray(detail.questionImages) ? detail.questionImages : q.questionImages,
                analysisImages: Array.isArray(detail.analysisImages) ? detail.analysisImages : q.analysisImages
              };
            }
            return q;
          });

          that.setData({
            questions: updatedQuestions,
            currentQuestionData: updatedQuestions[that.data.currentQuestion]
          });

          console.log('已更新题目数据，包含正确答案和解析');
        }

        // 更新用户积分（使用后端返回的实际积分）
        const currentUser = wx.getStorageSync('currentUser');
        if (currentUser && data.newBalance !== undefined) {
          // 使用后端返回的新余额
          currentUser.totalPoints = data.newBalance;
          wx.setStorageSync('currentUser', currentUser);

          // 同步到全局数据
          app.globalData.currentUser = currentUser;
          app.globalData.totalPoints = data.newBalance;

          console.log('积分已更新:', {
            old: currentUser.totalPoints - data.pointsEarned,
            earned: data.pointsEarned,
            new: data.newBalance
          });
        }

        // 显示结果
        that.setData({
          showResult: true,
          correctCount: data.correctCount,
          totalPoints: data.pointsEarned
        });

        wx.showToast({
          title: data.pointsEarned === 2 ? '首次全对！+2积分' : '完成挑战！+' + data.pointsEarned + '积分',
          icon: 'success',
          duration: 2000
        });

        // 通知首页刷新进度
        that.notifyHomePageRefresh();

        // 有新解锁的成就就恭喜一下（等积分 toast 播完再弹）
        that.showNewAchievements(data.newAchievements);
      })
      .catch(err => {
        console.log('=== 提交答案出错 ===');
        console.error('错误详情:', err);
        wx.hideLoading();
        console.error('提交失败:', err);
        wx.showToast({
          title: '提交失败，请重试',
          icon: 'none'
        });
      });
  },

  // 缓存 key 按用户隔离，格式需与 daily-challenge 的 getProgressKey 保持一致
  getProgressKey: function() {
    const userId = wx.getStorageSync('currentUserId') || 'unknown';
    const date = new Date();
    const month = ('0' + (date.getMonth() + 1)).slice(-2);
    const day = ('0' + date.getDate()).slice(-2);
    return 'challenge_' + userId + '_' + date.getFullYear() + '-' + month + '-' + day + '_progress';
  },

  // 解锁新成就时恭喜一下；多个则合并成一条，避免连续弹窗
  showNewAchievements: function(newAchievements) {
    if (!newAchievements || newAchievements.length === 0) {
      return;
    }

    const names = newAchievements.map(item => `${item.icon} ${item.name}`).join('、');

    setTimeout(function() {
      wx.showModal({
        title: '🎉 解锁新成就',
        content: names,
        showCancel: false,
        confirmText: '太棒了'
      });
    }, 2000);
  },

  notifyHomePageRefresh: function() {
    // 通知所有打开的daily-challenge页面刷新进度
    const pages = getCurrentPages();
    pages.forEach(page => {
      if (page.route === 'pages/daily-challenge/daily-challenge') {
        page.loadProgress && page.loadProgress();
      }
    });
  },

  /**
   * 规范化答案用于比较（与后端逻辑保持一致）
   * - 去除首尾空格
   * - 转为小写
   * - 去除所有空格
   */
  normalizeAnswer: function(answer) {
    if (!answer) {
      return '';
    }
    // 转字符串并去除首尾空格，转小写
    answer = String(answer).trim().toLowerCase();
    // 去除所有空格
    answer = answer.replace(/\s+/g, '');
    return answer;
  },

  backToHome: function() {
    // 返回前刷新首页进度
    this.notifyHomePageRefresh();
    wx.navigateBack();
  },

  openReview: function() {
    if (!this.data.questions.length) return;
    this.setData({ showResult: false, reviewMode: true, currentQuestion: 0,
      currentQuestionData: this.data.questions[0], showAnalysis: true, showCorrectAnswer: true,
      currentFeedback: '' });
    this.updateProgress();
  },

  retryQuestion: function() {
    if (this.data.reviewMode) return;
    const currentIndex = this.data.currentQuestion;
    const questions = this.data.questions.slice();
    let question = questions[currentIndex];
    // 仅第一次答错后的重试换位；保存在题目上，切换题目后也保持一致。
    if (question.type === 'choice' && this.data.attemptCount[currentIndex] === 1 &&
        !this.data.isCorrect && !this.data.showCorrectAnswer && !question.retryShuffled) {
      question = {
        ...question,
        ...shuffleChoiceOptions(question.options, question.optionOrder),
        retryShuffled: true
      };
      question.displayCorrectAnswer = displayedCorrectAnswer(question, this.data.optionLabels);
      questions[currentIndex] = question;
    }
    const answers = { ...this.data.answers };
    delete answers[currentIndex];

    this.setData({
      questions: questions,
      currentQuestionData: question,
      answers: answers,
      showAnalysis: false,
      showCorrectAnswer: false,
      currentFeedback: '',
      isCorrect: false
    });
  }
});
