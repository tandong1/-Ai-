# 商品采集、手动定价与 SKU 兑换

当前 `/api/product-admin.html` 已改为[手工普通商品管理](PRODUCT_MANUAL_ADMIN.md)，本页以下内容是旧版采集与 SKU 草稿流程说明，页面不再提供该流程入口。

本版本提供公开页面采集工具、商品草稿管理页面、京东云 OSS 图片转存、SKU 选择兑换、手动价格/库存维护以及订单履约。价格默认为空，管理员填写人民币计价基数后按 `ceil(价格分 × 3 / 200)` 换算积分。

## 采集结果与限制

已尝试读取 4 个文具和 1 个古币候选商品的公开详情页。页面仅返回通用商城信息，没有目标商品标题、图片、描述和 SKU。工具将其标为 `NEEDS_INPUT / PUBLIC_PAGE_HAS_NO_PRODUCT_DATA`，没有把商城图标当作商品图，也没有编造价格。

- 候选链接：`tools/product_import/candidates.json`。
- 可导入的候选草稿：`tools/product_import/candidate-drafts.json`。名称来自搜索候选，均标注待核验；古币真伪未核验。
- 本机原始采集记录：`data/product-drafts/`，不纳入 Git。
- 目前不使用拼多多授权密钥；只有页面公开提供且身份匹配的结构化商品资料才能自动提取。平台要求登录时由运营手动补全。
- 没有 OSS 服务端凭据，尚未实际上传图片；现有阿里云 SDK 不参与京东云上传。

## 部署

1. 备份数据库，已有库执行 `docs/migrations/20261231_repair_product_import.sql` 补齐商品表和字段；该脚本可重复执行，适用于此前迁移只执行一部分的库。新库使用 `docs/init.sql`。数据库必须先迁移，才能部署新后端。Docker 的初始化脚本只在数据库目录首次创建时运行，重启服务不会补建字段。
2. 使用 `openssl rand -hex 32` 生成独立的 `PRODUCT_ADMIN_TOKEN`，放入服务器 `.env`。至少 32 字符；未配置时管理 API 拒绝访问。令牌只给运营管理员，不能分发给小程序用户。
3. 重建后端并发布小程序。管理页面地址为后端的 `/api/product-admin.html`，生产环境须通过 HTTPS 访问。用户 JWT 不具备管理权限。
4. 打开页面填入管理员令牌，粘贴包含 `goods_id` 的拼多多 HTTPS 商品详情链接创建待补全草稿；也可导入单个草稿 JSON，或使用下方脚本批量导入候选草稿。短链和不含稳定商品 ID 的链接暂不支持直接在页面创建草稿。
5. 发布前确认 Bucket 不允许匿名上传、覆盖和删除；商品图片可公开读取。配置小程序图片访问域名。

本代码未自动执行生产迁移或部署；以实际执行记录为准。原有商品的积分不重算。现有 `shop.wxss` 的用户修改未被本功能覆盖。

服务器在项目目录执行（备份文件保存在当前目录）：

```sh
docker compose exec -T mysql sh -c 'exec mysqldump --single-transaction --no-tablespaces -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' > "study_system_$(date +%Y%m%d_%H%M%S).sql"
docker compose exec -T mysql sh -c 'exec mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' < docs/migrations/20261231_repair_product_import.sql
```

第二条命令无报错即完成补齐，无需重启后端。若仍报缺少字段，检查命令连接的数据库是否与后端 `DB_NAME` 相同。

## 运行采集工具

```sh
python3 -m venv .venv
.venv/bin/pip install -r tools/product_import/requirements.txt
.venv/bin/python tools/product_import/collect.py \
  --candidates tools/product_import/candidates.json \
  --out data/product-drafts
```

每个商品保存一个 JSON。重跑默认跳过已有文件；使用 `--retry` 将新结果写入 `.retry.json`，不覆盖已手工修改的草稿。网络和登录异常不会触发绕过验证码。价格始终留空，不采纳来源促销价。

`--candidates` 接受数组，每条包括 `sourceId`、`url`、`category` 和可选候选 `name`。当前只支持已有稳定商品 ID 的 HTTPS 链接，不自动解析未知商品 ID 的分享短链。

## 导入候选草稿

服务器配置好 `PRODUCT_ADMIN_TOKEN` 后，在运行脚本的终端设置相同令牌，以及 `PRODUCT_API_BASE`（例如 `https://你的域名/api`）。批量推送：

```sh
.venv/bin/python tools/product_import/import_candidates.py
```

默认推送 `candidate-drafts.json` 中的 5 条候选，均为草稿。重复来源 ID 不会重复建商品，也不会覆盖管理员已编辑的草稿。

## 图片转存

在运行采集脚本的终端配置 `.env.example` 中的 `PRODUCT_STORAGE_*` 环境变量。环境文件不会自动加载，不能把真实密钥写进仓库。

```sh
.venv/bin/python tools/product_import/collect.py \
  --file data/product-drafts/商品ID.json --upload \
  --push https://你的域名/api
```

只有配置了素材来源、商品图 URL 和 OSS 凭据后才能转存。当前下载仅允许拼多多图片域名，验证公网 IP、TLS、重定向、大小及实际图片格式，然后重编码为 JPEG，按内容哈希存储于 `mall/products/`。运营也可直接在京东云控制台上传自有素材，再把该前缀下的公开 URL 填入管理页面。

京东云使用 Boto3 的自定义 Endpoint 和 S3v4 接口。地址、区域和寻址参数仍须用实际账号完成连接验证；依据：[Boto3 S3 文档](https://docs.aws.amazon.com/boto3/latest/reference/services/s3.html)。

## 手工维护与发布

管理页可填写名称、描述、图片、规格、计价基数、库存、素材依据。规格标识可使用运营自定义的稳定编号，如 `manual-red-12`；不要把未知的多规格商品自动当成单规格。

- 价格留空可以保存，发布时每个 SKU 都必须有正数价格。
- 运费已计入基数，或明确由运营承担后，勾选运费确认。
- 本地库存是运营承诺可履约数量，不能以未知来源库存代替；至少一个规格有库存才能首次发布。
- 古币需确认是仿古纪念品/教具，还是已人工核验的真品；后台不会自动认证。
- 已发布商品再次导入不会重置库存。打开其草稿后，使用“更新已发布商品价格 / 库存并核验采购”按钮维护。操作会检查读取后的价格版本和库存是否变化，防止覆盖并发兑换。
- 采购核验有效期为 48 小时，到期暂停新兑换；维护操作刷新核验时间。现阶段没有自动同步任务。
- 已发布商品可单独修改名称、描述、分类和自有 OSS 图片；价格与库存使用“更新已发布商品价格 / 库存并核验采购”。规格集合不支持直接重新发布覆盖，修改资料不会重建 SKU 或重置库存。
- 管理页的“已导入商品”区显示最近 200 件商品，可打开对应草稿维护，或下架。重新上架前必须有库存，且采购价格和运费的核验时间仍在 48 小时内；过期时先进入“查看 / 维护”重新确认。
- 草稿编辑按草稿 ID 和版本提交；来源商品 ID 固定，不能在编辑时切换到另一条草稿。刚发布完成后页面会切换为已发布状态，避免重复发布。
- 价格变化时，用户须重新打开商品选择规格确认。已兑换订单不追加扣分。

管理页面也可查看最近 200 条订单、登记物流、完成订单和取消未发货订单。取消与退积分、回补库存处于同一事务，重复调用只退款一次。

## 验证与当前交付边界

```sh
node --test miniprogram-1/tests/*.test.js
python3 -m unittest discover -s tools/product_import -p 'test_*.py'
mvn -f study-backend/pom.xml -Dtest=GiftExchangeServiceTest,ProductImportServiceTest,ProductPublishTest test
```

后端专项测试使用 H2 MySQL 模式验证草稿去重、发布、手动改价、价格留空拦截、独立管理权限、SKU 库存并发及退款。生产前仍需 MySQL 集成、OSS 上传及微信真机验证；未声称 H2 等价于生产 MySQL。

尚未交付：自动关键词选品、数据库任务队列、定时同步、后台任务进度、完整管理员审计、全量分页搜索、真伪鉴定、拼多多自动采购和自动支付。
