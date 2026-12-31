# 题目图片维护与发布

题干、解析可各绑定最多 9 张 JPEG/PNG 图片。学生只能查看与放大，仍通过文字选项作答。图片保存在京东云 OSS 的 `mini-program-nephew/learning/questions/`；历史记录保存提交时的图片快照。

## 部署顺序

1. 备份数据库，暂停旧版题目下发与答题请求，执行一次 `docs/migrations/20261223_question_images.sql`。迁移会保守锁定全部存量题目；图片试点使用新建且尚未投放的选择题。
2. 部署新后端，设置独立的 `QUESTION_ADMIN_TOKEN`（至少 32 字符）、`QUESTION_STORAGE_*` 变量。默认 `QUESTION_STORAGE_ENABLED=false`，学习端读图不受开关影响。
3. 核验指定 Bucket 的服务端上传、匿名读取、匿名写入拒绝、HTTPS 与微信真机访问。确认不影响同 Bucket 其他素材后，再收紧截图所示“公有读写”权限，服务端写入仅授权 `learning/questions/`。
4. 发布新版小程序。灰度期间题目文字应足以独立作答；新版覆盖后再投放纯图片题。

不要将 OSS 凭据或管理员令牌写入静态页面、小程序或仓库。上传失败的资产留有 `failed` 记录，未保存的上传留有 `ready` 记录；一期不自动删除对象，需人工核对后处理。

## 管理流程

访问 `/api/question-image-admin.html`，输入独立题目管理员令牌，点击“刷新列表”查看最近 20 道选择题；点击题目即可加载，也可以手动输入题目 ID。加载后核对题干与解析。分别选择文件上传，设置可选图片说明，用“上移/下移”调整顺序，最后点“保存图片顺序”。令牌只保存在当前页面内存。上传本身不会更改题目；退出而未保存时原绑定不变。

首次 `/questions/daily` 下发会永久锁定该题图片，已锁定题目只可查看。两个管理员同时保存时，后保存者收到 409，应重新加载核对后再操作。历史答题记录始终引用提交时的图片对象，不因后续解绑而删除。

## API

学习端以下逐题响应增加 `questionImages`、`analysisImages`，无图片时为 `[]`：`GET /api/questions/daily`、`GET /api/questions/daily/completed`、`POST /api/questions/submit`、`GET /api/questions/records`、`GET /api/questions/records/detail`。每项包含 `assetId`、`url`、`width`、`height`、`alt`；历史接口只读取记录快照。

管理端使用请求头 `X-Question-Admin-Token`：

| 请求 | 用途 |
| --- | --- |
| `GET /api/admin/questions/recent` | 按 ID 倒序返回最近 20 道选择题的摘要与锁定状态 |
| `GET /api/admin/questions/{id}/images` | 读取题目摘要、两组图片、版本与锁定状态 |
| `POST /api/admin/questions/{id}/image-assets` | multipart `file` 与 `usage=question\|analysis`；上传后返回资产预览信息 |
| `PUT /api/admin/questions/{id}/images` | 原子保存两个图片数组与版本 |

保存示例：

```json
{
  "mediaVersion": 0,
  "questionImages": [{"assetId": "上传返回的 UUID", "alt": "三角形示意图"}],
  "analysisImages": []
}
```

两个数组必须显式给出，数组顺序即展示顺序。每张图不超过 10 MiB、单边不超过 10000 像素、总像素不超过 2000 万。服务端校验真实格式与资产归属，并重新编码以去除 EXIF 和校正方向。错误分别以 HTTP 400/403/404/409/413/415/503 返回项目的 `Result` 格式。
