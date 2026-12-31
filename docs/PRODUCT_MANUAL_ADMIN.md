# 手工商品管理

管理页：`https://你的域名/api/product-admin.html`。使用独立的 `PRODUCT_ADMIN_TOKEN`，页面不保存令牌。

在页面中填写商品名称、人民币价格、库存和描述，上传 1～10 张 JPEG/PNG 图片，调整图片顺序后保存。后端按 `ceil(价格（元）×1.5)` 计算积分，写入 `gifts.points_required`。例如 19.90 元是 30 积分。编辑时价格留空会保留原积分；当前数据库只存兑换积分，不反推人民币价格。新商品为普通实物礼物，不需要 SKU。旧商品也可在此编辑；旧版 SKU 商品不会显示在此列表或小程序礼物页。

上传接口 `POST /api/admin/products/manual/images` 接收 multipart 字段 `file`，需要 `X-Product-Admin-Token`。服务端验证 JPEG/PNG、大小和尺寸，重新编码后上传到京东云 OSS 的 `mini-program-nephew` Bucket 的 `mall/products/` 前缀；保存商品时使用上传返回的公开 HTTPS 地址。图片依数组顺序展示，小程序在多张图片时自动轮播。

上传图片时，如果 Nginx 仍使用默认的约 1 MiB 请求体限制，它会在请求到达后端前返回 HTML 格式的 HTTP 413。管理页遇到 413 会自动压缩图片至 900 KiB 以下后重试。若想保留原图质量，建议在当前域名的 Nginx `server` 配置中设置 `client_max_body_size 12m;`，然后执行 `nginx -t` 和 `systemctl reload nginx`。后端的单文件限制为 10 MiB、请求限制为 11 MiB；不要把 Nginx 限制设得更小。

服务器 `.env` 至少配置：

```dotenv
PRODUCT_ADMIN_TOKEN=至少32字符的随机令牌
PRODUCT_STORAGE_BUCKET=mini-program-nephew
PRODUCT_STORAGE_REGION=cn-north-1
PRODUCT_STORAGE_ENDPOINT=https://s3.cn-north-1.jdcloud-oss.com
PRODUCT_STORAGE_PUBLIC_BASE_URL=https://mini-program-nephew.s3.cn-north-1.jdcloud-oss.com
PRODUCT_STORAGE_ACCESS_KEY_ID=京东云访问密钥ID
PRODUCT_STORAGE_SECRET_ACCESS_KEY=京东云访问密钥Secret
```

已有数据库须先完成 `docs/migrations/20261231_repair_product_import.sql`，以便兑换记录和商品表字段齐全。本次手工商品功能不新增数据库字段。在服务器更新代码后运行 `docker compose up -d --build backend`，使配置和新接口生效。Bucket 中的商品图片须可公开读取，小程序需配置该 HTTPS 域名为合法图片域名。不要把真实密钥提交到 Git。编辑旧礼物时，若原图片不在自有 OSS，请重新上传图片后保存。

兑换订单在同一页面查看：待发货为黄色，登记物流后为绿色已发货；未发货订单可取消并退还积分，已退款为红色。取消操作会在同一事务中回补积分和库存，重复操作不会重复退款；已发货订单不能取消退款。小程序兑换记录同步显示这些状态和物流单号。
