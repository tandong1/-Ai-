# 公告部署与维护

公告位于每日挑战首页任务横幅下方，最多显示 1 条，选择有效公告中 `sort_order` 最大的一条（不受置顶影响）。点击后先展示所选公告全文，再在下方连续展示其他公告全文，每批 5 条，支持上滑或点击加载更多。采用现有登录鉴权；没有有效公告时首页隐藏模块。学习用户不能发布或修改公告。

## 部署

1. 备份数据库，对现有数据库执行 `docs/migrations/20261229_announcements.sql`。该脚本只新增 `announcements` 表，可以重复执行；新数据库通过 `docs/init.sql` 建表。
2. 发布后端及新版小程序。无需配置 OSS 或新增环境变量。
3. 使用下列 SQL 维护内容。迁移不会创建或启用测试公告。

所有配置时间为北京时间（Asia/Shanghai）；维护会话使用 `SET time_zone = '+08:00'`。应用按北京时间判断发布/到期，API 时间带 `+08:00`。MySQL 须为支持 CHECK 约束的 8.0.16 或更新版本；生产环境迁移执行前检查版本。

## 新建、启用、排序与下线

```sql
SET time_zone = '+08:00';
INSERT INTO announcements
  (title, summary, content, enabled, is_pinned, sort_order, publish_at, expire_at)
VALUES
  ('欢迎来到星际任务站', '每天探索一点新知识。',
   CONCAT('欢迎小小探索家！', CHAR(10), '选择目标星球，开启今天的学习旅程吧。'),
   FALSE, FALSE, 0, '2026-12-29 08:00:00', NULL);
SET @announcement_id = LAST_INSERT_ID();

-- 核对后启用；未来发布时间的公告届时才会展示。
SELECT * FROM announcements WHERE id = @announcement_id;
UPDATE announcements SET enabled = TRUE WHERE id = @announcement_id;

-- 修改内容或排序；下一次请求生效。
UPDATE announcements SET is_pinned = TRUE, sort_order = 10 WHERE id = @announcement_id;

-- 下线（保留维护记录）。
UPDATE announcements SET enabled = FALSE WHERE id = @announcement_id;
```

跨数据库会话操作时使用实际 ID 替换 `@announcement_id`。正文仅支持纯文本和换行，不解释 HTML/Markdown，不提供链接跳转。标题最多 100 字、摘要最多 200 字、正文最多 10000 字。空摘要自动从正文生成。结束时间为空表示长期有效，否则须晚于开始时间。

首页选择：sort_order 从大到小 → 发布时间从新到旧 → ID 从大到小，取 1 条。详情下方的其他公告及独立列表：置顶优先 → sort_order 从大到小 → 发布时间从新到旧 → ID 从大到小；其他公告排除当前公告，避免重复展示。需求中的 sort 对应数据库现有 `sort_order` 字段，本次不改表。开始时间包含边界，结束时间不包含边界。

## 更新与故障行为

每次进入首页重新读取公告；下线不会推送到已经打开的页面，点击详情或重新进入时再次校验。列表从详情返回时保留已加载页，避免阅读位置被重置；可下拉刷新获取最新排序。详情遇到下线、过期或不存在的 ID 显示统一提示。

公告请求失败不会阻塞首页答题、积分或刮奖；首页隐藏公告，列表/详情提供重试入口。关闭或回滚功能可先将公告设为停用，保留表和内容即可；旧版小程序不受新增表影响。

## 验证

- `node --test miniprogram-1/tests/*.test.js`
- 在 `study-backend` 中运行 `mvn -Dtest=AnnouncementServiceTest test`。
- 后端测试使用 H2 验证查询、时间边界、排序、HTTP 错误和即时配置更新；生产 MySQL 迁移及真机布局仍须部署验收。

2026-12-30 复查：已修复公告列表返回后重置分页、首页公告刷新引起布局跳动的问题。本次单条首页及连续阅读改造后，小程序 32 项测试通过；后端公告 7 项测试通过（使用本地 Java 21 编译为项目要求的 Java 17 目标）。已检查页面注册、JSON、JavaScript 语法及初始化/迁移建表语句一致性。服务器 study_system 的 announcements 表已在本次会话中创建并验证。本次排序与连续阅读改造不改表，尚未发布新版后端/小程序或完成真机视觉验收。

新版前端使用 `/announcements/home` 和 `/announcements/feed`，发布时先更新后端，再发布小程序；旧列表和单篇详情接口继续兼容。
