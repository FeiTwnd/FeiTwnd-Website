# 升级指南（2026-09 安全与工程化更新）

本文汇总本轮更新中**需要使用者动手**的部分：数据库迁移、配置新增、Nginx 调整、行为变更与验证步骤。适用于本次更新之前已经部署过的环境；全新部署直接按 README 走即可，无需执行本文的迁移 SQL。

> 涉及数据库的迁移脚本统一放在 `Backend/FeiTwnd-server/src/main/resources/database/migration/` 下。

---

## 一、数据库迁移（必须）

### 1. 访客身份改造

访客身份从"设备指纹唯一"改为"服务端签发身份key（第一方 Cookie）"，需要给 `visitors` 表加列并调整索引：

```bash
# 先备份
mysqldump -u root -p FeiTwnd visitors > visitors_backup_$(date +%Y%m%d).sql
```

执行 `Backend/FeiTwnd-server/src/main/resources/database/migration/2026-09-10-visitor-identity.sql`，它会：

1. 新增 `visitors.visitor_key`（可空、唯一）；
2. 删除 `uk_visitor_fingerprint` 唯一索引，改为普通索引 `idx_fingerprint`。

执行前建议 `show index from visitors;` 确认唯一索引名确实是 `uk_visitor_fingerprint`。存量行保持原样，访客下次访问时由后端自动"认领"并绑定身份key，历史浏览记录不受影响。

> 如果先发布代码、后执行脚本，插入会退化为复用同指纹记录并打印告警，站点不会报错；但仍建议先迁移后发布。

### 2. 口令哈希

无需 DDL：新密码使用 PBKDF2 存入 `admin.password`（`varchar(255)` 足够）。历史单轮 SHA-256 哈希在管理员**登录成功后自动升级**为 PBKDF2，无需人工处理。

---

## 二、配置新增（必须）

### 1. JWT 密钥（强制）

后端启动时会校验 `feitwnd.jwt.secret-key`：仍是文档示例值会**直接拒绝启动**，长度不足 32 字符会告警。

```yaml
feitwnd:
  jwt:
    secret-key: <至少32位随机字符串>
```

Docker 部署必须在 `.env` 配置 `JWT_SECRET_KEY`（未配置时 compose 会直接报错提示），可用 `openssl rand -base64 48` 生成。已经配置过随机密钥的环境无需改动。

### 2. 访客身份 Cookie

```yaml
feitwnd:
  visitor:
    cookie-name: feitwnd_visitor   # 身份Cookie名，一般不用改
    cookie-domain: .yourdomain.com # 多个子站共享访客身份时填顶级域名；留空仅当前域名
    cookie-max-age-days: 400       # 有效期(天)
```

Docker 部署对应环境变量 `VISITOR_COOKIE_DOMAIN`。

### 3. 跨域白名单

后端不再默认允许任意来源跨域（原配置允许所有来源且携带凭据）：

```yaml
feitwnd:
  cors:
    allowed-origins:   # 留空=关闭跨域；前后端分域部署时填完整来源，逗号分隔
```

Docker 部署对应环境变量 `CORS_ALLOWED_ORIGINS`。

### 4. 其他 Docker 环境变量

| 变量 | 必填 | 说明 |
|---|---|---|
| `JWT_SECRET_KEY` | 是 | 至少 32 位随机字符串，未配置启动失败 |
| `VISITOR_COOKIE_DOMAIN` | 否 | 多子站共享访客身份时填 `.yourdomain.com` |
| `CORS_ALLOWED_ORIGINS` | 否 | 跨域白名单，留空关闭跨域 |

---

## 三、Nginx 调整（强烈建议，涉及限流是否有效）

### 1. 清理可伪造的 CDN 头（关键）

后端现在只信任 Nginx 注入的 `X-Real-IP`。请在每个 `/api/` 反代位置确认：

```nginx
proxy_set_header CF-Connecting-IP "";
proxy_set_header True-Client-IP "";
proxy_set_header Ali-CDN-Real-IP "";
proxy_set_header X-Real-IP $remote_addr;
proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
```

`docker/nginx/` 下的模板已经改好，宿主机自建 Nginx 需要手动同步。

### 2. 请求体上限

上传上限为 60MB，Nginx 建议给到 `100m`（与后端 `max-request-size` 对齐，给 multipart 封装留余量）：

```nginx
client_max_body_size 100m;
```

### 3. API 超时与连接复用

```nginx
location /api/ {
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_read_timeout 300s;   # AI 等长耗时接口
}
```

### 4. 安全响应头与默认 server

```nginx
add_header X-Content-Type-Options nosniff always;
add_header X-Frame-Options SAMEORIGIN always;
add_header Referrer-Policy strict-origin-when-cross-origin always;
# HTTPS 站点再加：add_header Strict-Transport-Security "max-age=31536000" always;

server {
    listen 80 default_server;
    server_name _;
    return 444;   # 未知 Host 直接断开
}
```

### 5. 接入 CDN 时还原真实 IP

```nginx
set_real_ip_from <CDN回源网段>;
real_ip_header X-Forwarded-For;
real_ip_recursive on;
```

不还原会导致 Nginx/后端把 CDN 节点 IP 当成访客，限流会误伤全体用户。

更完整的抗流量攻击方案见 [anti-flood-hardening.md](anti-flood-hardening.md)。

---

## 四、行为变更（破坏性，需知悉）

| 变更 | 影响 | 应对 |
|---|---|---|
| 访客写操作只认第一方 Cookie | 不再支持 `X-Visitor-Token` 请求头；**必须先部署新后端**，新前端不再发送令牌 | 按"先后端、后前端"顺序发布；访客清空 Cookie 后需重新打开一次页面再评论 |
| 公开评论/留言不再返回 `email_or_qq`，改为返回 `avatar` | 第三方二开若依赖 `emailOrQq` 需改用 `avatar`；该字段只在填写QQ号或QQ邮箱时有值，其它邮箱一律为空 | 仅管理端接口保留邮箱 |
| 悄悄话（`is_secret`）只在查询侧对本人可见 | 之前所有人可见的悄悄话不再公开 | 无需操作 |
| 未审核内容只对本人可见 | 前端传入的 `visitorId` 参数被忽略 | 前端无需改动（新前端已同步） |
| `pageSize` 上限 100 | 超过会返回 400 | 调整调用方分页大小 |
| 文章浏览量 30 分钟内按访客/IP 去重 | 同一人反复刷新不再累计 | 属预期防刷行为 |
| 跨域默认关闭 | 前后端分域部署需显式配置白名单 | 见第二节第 3 点 |
| 未知异常不再回显异常类名 | 排障请看服务端日志 | 无需操作 |
| 管理员口令自动升级 PBKDF2 | 首次登录耗时略增（约百毫秒） | 无需操作 |

---

## 五、部署顺序与回滚

推荐顺序：

1. 执行数据库迁移 SQL（第一节）；
2. 补配置（第二节）与 Nginx 调整（第三节）；
3. 重新打包并部署后端（`mvn clean package -DskipTests`，Docker 则重建镜像）；
4. 重新构建并部署前端（`pnpm build`，四个站点都要）；
5. 按第六节验证。

回滚：后端与前端需成对回滚（旧后端要求 `X-Visitor-Token`，新前端不再发送）。数据库迁移是向后兼容的（多一列、索引调整），无需回滚。

---

## 六、验证清单

- [ ] 后端启动日志出现 JWT 校验相关告警（若密钥过短），或正常启动
- [ ] 浏览器 DevTools → Application → Cookies 出现 `feitwnd_visitor`，HttpOnly、过期约 400 天
- [ ] 同一浏览器连续浏览多页：访客表同一行 `total_views` 递增，不再新增行
- [ ] 评论/留言/点赞/订阅在登录访客（有 Cookie）下正常，清空 Cookie 后提示需要重新访问页面
- [ ] 公开评论接口响应中不再包含 `emailOrQq`，填写QQ号或QQ邮箱的评论能正常显示QQ头像（`avatar` 有值）
- [ ] `GET /api/blog/article/page?pageSize=1000` 返回参数错误
- [ ] 连续刷新同一篇文章：浏览量在 30 分钟内只 +1
- [ ] 上传 30MB 左右大图成功（Nginx 上限已调整）
- [ ] 管理端访客列表不再返回 `visitorKey` 字段

---

## 七、备份与监控（建议）

仓库的 `docker/` 目录新增了备份与巡检脚本（用法见脚本头部注释与 `docker/README.md`）：

```bash
# 数据库备份（保留最近 7 份）
./docker/backup.sh

# 站点与资源巡检（后端 /health、站点状态码、磁盘、证书有效期）
./docker/monitor.sh
```

建议配合宿主 cron 定时执行，并把输出接入邮件或告警渠道。费用阈值告警（阿里云/腾讯云）仍是最先要做的一项，见 README「OSS 防盗刷配置」。
