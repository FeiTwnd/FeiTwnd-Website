# FeiTwnd Docker 部署指南

> **重要提醒**: 文档中的域名 `example.com`、`admin.example.com` 等仅为示例，请根据实际情况替换为你自己的域名。

本项目支持使用 Docker 进行快速部署，包含后端 Java 应用、MySQL、Redis 和 Nginx 反向代理。

## 目录结构

```
FeiTwnd/
├── Dockerfile              # 后端应用镜像
├── docker-compose.yml     # 服务编排
└── docker/
    ├── .env.example       # 环境变量示例 (复制为 .env 后修改)
    ├── backup.sh          # MySQL 备份脚本（导出到 backups/，默认保留最近 7 份）
    ├── monitor.sh         # 服务监控脚本（健康检查/站点状态/磁盘/证书）
    ├── nginx/
    │   ├── nginx.conf          # Nginx 主配置
    │   ├── conf.d/
    │   │   └── feitwnd-backend.conf  # 后端代理配置
    │   └── sites-enabled/
    │       └── feitwnd.cc      # 前端站点配置（使用自己的域名时需重命名该文件并修改 server_name/root）
    ├── app/
    │   └── logs/           # 后端日志目录（bind mount，需存在且对容器内非 root 用户可写）
    ├── backups/            # 数据库备份输出目录（由 backup.sh 生成，产物不入库）
    ├── mysql/
    │   └── init/           # MySQL 初始化脚本
    └── html/               # 前端静态文件目录
```

## 前置要求

- Docker >= 20.10
- Docker Compose >= 2.0
- 域名已解析到服务器（用于 HTTPS）

## 部署步骤

### 1. 配置环境变量

```bash
# 注意：.env 必须放在仓库根目录（与 docker-compose.yml 同级），docker compose 只读取该位置的 .env
cp docker/.env.example .env
```

编辑 `.env` 文件，**必须修改以下配置**：

```bash
# ============================================
# MySQL配置 (必须修改)
# ============================================
MYSQL_ROOT_PASSWORD=your_root_password_here
MYSQL_PASSWORD=your_password_here

# ============================================
# JWT密钥 (必须修改!)
# ============================================
# 使用随机字符串生成，至少32位
# 可以使用: openssl rand -base64 32
JWT_SECRET_KEY=your-very-long-random-secret-key-here-change-this

# ============================================
# 阿里云OSS配置 (必须修改)
# ============================================
ALIOSS_ENDPOINT=oss-cn-shanghai.aliyuncs.com
ALIOSS_ACCESS_KEY_ID=your-access-key-id
ALIOSS_ACCESS_KEY_SECRET=your-access-key-secret
ALIOSS_BUCKET_NAME=your-bucket-name
# 可选：CDN 加速域名（配合私有 Bucket + CDN 私有回源防盗刷），留空则使用 OSS 直链
ALIOSS_CDN_DOMAIN=

# ============================================
# 邮件配置 (必须修改)
# ============================================
EMAIL_PERSONAL=YourName
EMAIL_FROM=your-email@example.com

# ============================================
# 访客登录验证码 (必须修改)
# ============================================
VISITOR_VERIFY_CODE=123456

# ============================================
# 网站URL配置 (替换为你的实际域名)
# ============================================
WEBSITE_TITLE=YourSiteTitle
WEBSITE_HOME=https://example.com
WEBSITE_ADMIN=https://admin.example.com
WEBSITE_CV=https://cv.example.com
WEBSITE_BLOG=https://blog.example.com
```

### 2. 初始化数据库

**无需手动导入**：MySQL 容器首次启动时会自动执行 `docker/mysql/init/feitwnd.sql`（挂载到 `/docker-entrypoint-initdb.d`），自动创建 `FeiTwnd` 数据库、`feitwnd` 用户及全部数据表。

> 已包含：管理员账号、游客账号、系统配置等初始数据。初始 SQL 中管理员/游客账号为 `xxx` 占位符，**登录前需先修改数据库**：用户名改为你自己的，密码需用后端测试类 `FeiTwndBackendApplicationTests.testPassword` 生成加密值（SHA-256(password+salt)）后更新（详见根目录 README"快速开始"章节）。

### 3. 放入前端静态文件

构建前端项目后，将静态文件放入对应目录：

```bash
# 主站
mkdir -p docker/html/example.com/html
cp -r ../Frontend-Home/dist/* docker/html/example.com/html/

# 博客
mkdir -p docker/html/blog.example.com/html
cp -r ../Frontend-Blog/dist/* docker/html/blog.example.com/html/

# 简历
mkdir -p docker/html/cv.example.com/html
cp -r ../Frontend-Cv/dist/* docker/html/cv.example.com/html/

# 管理后台
mkdir -p docker/html/admin.example.com/html
cp -r ../Frontend-Admin/dist/* docker/html/admin.example.com/html/
```

> 目录名中的域名（如 `blog.example.com`）必须与 `docker/nginx/sites-enabled/` 配置里的 `server_name` 和 `root` 保持一致（默认配置为 `feitwnd.cc` 系列域名，使用自己的域名时请统一修改）。

### 4. 创建后端日志目录（首次部署必须先做）

后端容器以非 root 用户（uid 1000）运行，日志写入 bind mount 的 `docker/app/logs/`。若宿主机上该目录不存在，Docker 会以 root 身份自动创建 root 属主的目录，导致容器内非 root 用户没有写权限，出现启动失败或日志写不进去的问题。首次部署先执行：

```bash
mkdir -p docker/app/logs && sudo chown -R 1000:1000 docker/app/logs
```

> 仓库已用 `docker/app/logs/.gitkeep` 保留该目录，克隆后目录即存在；但 bind mount 使用的是宿主机目录的属主与权限，仍建议执行上面的 `chown` 确认 uid 1000 可写。

### 5. 构建并启动服务

```bash
# 构建并启动所有服务
docker compose up -d --build

# 查看运行状态
docker compose ps

# 查看日志
docker compose logs -f
```

### 6. 启用 AI 摘要模块（可选）

默认镜像不包含 AI 模块（包体最小）。如需启用，在 `.env` 中设置：

```bash
AI_ENABLED=true            # 以 -Pwith-ai 构建镜像（包含 langchain4j）
AI_BASE_URL=https://api.deepseek.com/v1   # OpenAI 兼容协议接口地址
AI_API_KEY=your-api-key    # 模型 API 秘钥
AI_MODEL_NAME=deepseek-chat
```

然后重新构建启动：

```bash
docker compose up -d --build backend
```

启用后管理端文章编辑页会出现"AI 生成摘要"开关（详见根目录 README 的"AI 摘要模块"章节）。

### 7. 配置 HTTPS（可选）

#### 推荐的 TLS 终结方式：宿主机 Nginx/Caddy 或云负载均衡

推荐在**宿主机上运行的 Nginx/Caddy**（或云厂商负载均衡/CLB、CDN）终结 TLS，容器内的 Nginx 继续只监听 80 并做反向代理与静态文件服务。原因：

- 证书不写入容器可写层，`docker compose down/up`、镜像重建都不会丢失证书，续期逻辑与容器生命周期解耦
- 宿主机上的 certbot/acme.sh 直接管理 `/etc/letsencrypt`，续期后只需 reload 宿主机的 Nginx
- 云负载均衡还能顺带承担 WAF、限流与证书自动轮转

配置方式：宿主机 Nginx 监听 443 并 `proxy_pass http://127.0.0.1:80;`（对应容器映射出来的 80 端口），容器内 `docker/nginx/sites-enabled/` 无需改动 SSL 部分。

#### Certbot 续期 + reload 可重复步骤（宿主机方案）

```bash
# 1. 首次签发（webroot 模式，宿主机 Nginx 需能提供 /.well-known/acme-challenge/）
sudo certbot certonly --webroot -w /var/www/certbot \
  -d example.com -d blog.example.com -d cv.example.com -d admin.example.com

# 2. 续期演练（不真正续期，确认配置可用）
sudo certbot renew --dry-run

# 3. 续期后自动 reload 宿主机 Nginx：写入 deploy hook（只需执行一次）
#    该 hook 在每次成功续期后触发，避免证书更新了但 Nginx 仍加载旧证书
sudo tee /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh > /dev/null <<'HOOK'
#!/bin/sh
nginx -t && systemctl reload nginx
HOOK
sudo chmod +x /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh

# 4. 确认续期定时器已启用（certbot 安装后一般自动创建）
systemctl list-timers | grep certbot

# 5. 手动触发一次续期验证整条链路
sudo certbot renew --force-renewal
curl -vI https://example.com 2>&1 | grep -i 'expire\|subject'
```

> 若坚持在容器内申请证书，请务必将 `/etc/letsencrypt` 以 volume 形式持久化，否则容器重建后证书丢失；本仓库当前 compose 未挂载该目录，因此推荐上面的宿主机方案。

#### 使用 Certbot 自动配置（容器内，仅供临时验证）

```bash
# 进入 Nginx 容器
docker exec -it feitwnd-nginx sh

# 安装 Certbot
apk add certbot python3

# 申请证书（需要域名已解析）
certbot certonly --webroot -w /var/www/example.com/html -d example.com
certbot certonly --webroot -w /var/www/blog.example.com/html -d blog.example.com
certbot certonly --webroot -w /var/www/cv.example.com/html -d cv.example.com
certbot certonly --webroot -w /var/www/admin.example.com/html -d admin.example.com
```

#### 手动配置 HTTPS

编辑 `docker/nginx/sites-enabled/example.com`，添加 SSL 配置：

```nginx
server {
    listen 443 ssl http2;
    server_name example.com;

    ssl_certificate /etc/letsencrypt/live/example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/example.com/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_ciphers ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256;

    # ... 其他配置
}

# HTTP 重定向到 HTTPS
server {
    listen 80;
    server_name example.com;
    return 301 https://$server_name$request_uri;
}
```

## 环境变量说明

| 变量名 | 必填 | 说明 | 默认值 |
|--------|------|------|--------|
| `MYSQL_ROOT_PASSWORD` | 是 | MySQL root 密码 | - |
| `MYSQL_PASSWORD` | 是 | MySQL feitwnd 用户密码 | - |
| `REDIS_PASSWORD` | 否 | Redis 认证密码；填写后 Redis 与后端同时启用认证（两端必须一致），留空表示不设密码 | - |
| `JWT_SECRET_KEY` | 是 | JWT 签名密钥，建议至少32位随机字符串 | - |
| `JWT_TTL` | 否 | JWT 过期时间(毫秒) | 86400000 (24小时) |
| `ALIOSS_ENDPOINT` | 是 | 阿里云 OSS 地域节点 | - |
| `ALIOSS_ACCESS_KEY_ID` | 是 | 阿里云 AccessKey ID | - |
| `ALIOSS_ACCESS_KEY_SECRET` | 是 | 阿里云 AccessKey Secret | - |
| `ALIOSS_BUCKET_NAME` | 是 | 阿里云 OSS Bucket 名称 | - |
| `ALIOSS_CDN_DOMAIN` | 否 | CDN 加速域名（配合私有 Bucket + CDN 私有回源防盗刷），留空使用 OSS 直链 | - |
| `EMAIL_PERSONAL` | 是 | 邮件发送者昵称 | - |
| `EMAIL_FROM` | 是 | 邮件发送者邮箱 | - |
| `VISITOR_VERIFY_CODE` | 是 | 访客登录验证码 | - |
| `VISITOR_COOKIE_DOMAIN` | 否 | 访客身份Cookie作用域，多子站共享访客身份时填 `.yourdomain.com` | 留空仅当前域名 |
| `CORS_ALLOWED_ORIGINS` | 否 | 跨域白名单，逗号分隔的完整来源；同源反代部署留空即关闭跨域 | 留空关闭 |
| `WEBSITE_TITLE` | 否 | 网站标题 | - |
| `WEBSITE_HOME` | 否 | 首页地址 | - |
| `WEBSITE_ADMIN` | 否 | 管理后台地址 | - |
| `WEBSITE_CV` | 否 | 简历地址 | - |
| `WEBSITE_BLOG` | 否 | 博客地址 | - |
| `AI_ENABLED` | 否 | 是否构建并启用 AI 摘要模块 | false |
| `AI_BASE_URL` | 否 | 模型接口地址（OpenAI 兼容协议） | https://api.deepseek.com/v1 |
| `AI_API_KEY` | 否 | 模型 API 秘钥 | - |
| `AI_MODEL_NAME` | 否 | 模型名称 | deepseek-chat |

## 常用命令

```bash
# 启动服务
docker compose up -d

# 停止服务
docker compose down

# 重启服务
docker compose restart

# 查看日志
docker compose logs -f backend    # 后端日志
docker compose logs -f nginx       # Nginx 日志
docker compose logs -f mysql       # MySQL 日志
docker compose logs -f redis       # Redis 日志

# 进入容器
docker exec -it feitwnd-backend sh
docker exec -it feitwnd-mysql mysql -uroot -p
docker exec -it feitwnd-redis redis-cli

# 重新构建后端
docker compose build backend
docker compose up -d backend
```

## 备份与监控

仓库在 `docker/` 下提供两个可直接被 cron 调用的脚本，均已加执行权限。

### 数据库备份 docker/backup.sh

```bash
# 手动备份一次（默认保留最近 7 份）
bash docker/backup.sh

# 覆盖默认值：保留 14 份、指定库名/容器名
BACKUP_KEEP=14 MYSQL_DATABASE=FeiTwnd MYSQL_CONTAINER=feitwnd-mysql bash docker/backup.sh
```

- 默认通过 `docker compose exec -T mysql mysqldump` 导出，gzip 压缩后存为 `docker/backups/FeiTwnd_YYYYmmdd_HHMMSS.sql.gz`
- 先写临时文件再改名，mysqldump 中途失败不会留下半截备份；导出成功后自动清理，只保留最近 `BACKUP_KEEP` 份（默认 7）
- 库名/账号/密码默认从仓库根目录 `.env` 读取，可用环境变量覆盖：`MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD`、`MYSQL_SERVICE`、`MYSQL_CONTAINER`、`BACKUP_DIR`、`BACKUP_KEEP`、`ENV_FILE`

cron 示例（每天 03:30 备份，输出追加到日志文件）：

```bash
# crontab -e 中添加（部署目录按实际路径调整）
30 3 * * * cd /opt/FeiTwnd && /bin/bash docker/backup.sh >> /var/log/feitwnd-backup.log 2>&1
```

> 建议把备份再同步到异地（对象存储或另一台机器），只保留本机若干份无法防范磁盘损坏。
> 恢复示例：`gunzip < docker/backups/FeiTwnd_xxx.sql.gz | docker compose exec -T mysql mysql -ufeitwnd -p FeiTwnd`

### 服务监控 docker/monitor.sh

```bash
# 静默模式：全部正常时无输出、退出码 0；有异常才输出并返回 1（适合 cron 告警）
bash docker/monitor.sh

# 查看全部检查项
VERBOSE=1 bash docker/monitor.sh

# 附带 SSL 证书检查（默认关闭，需显式指定域名）
SSL_DOMAINS="example.com blog.example.com cv.example.com admin.example.com" bash docker/monitor.sh
```

检查项与可覆盖变量：

| 检查项 | 说明 | 相关变量 |
|--------|------|----------|
| 后端健康 | 请求 `/health`，期望返回 200 | `BACKEND_HEALTH_URL`、`CURL_TIMEOUT` |
| 站点状态 | 四个站点状态码，期望 2xx/3xx（跟随跳转） | `SITE_URLS` |
| 磁盘使用率 | 达到阈值即告警 | `DISK_PATH`、`DISK_THRESHOLD`（默认 85） |
| SSL 证书 | 剩余天数低于阈值即告警 | `SSL_DOMAINS`、`SSL_PORT`、`SSL_WARN_DAYS`（默认 14） |

cron 示例（每 5 分钟检查一次；cron 配置了 `MAILTO` 时异常 stdout 会转成告警邮件）：

```bash
*/5 * * * * cd /opt/FeiTwnd && /bin/bash docker/monitor.sh
```

> 接入 systemd timer、Prometheus textfile collector 或钉钉/企业微信机器人时，也可直接调用该脚本并读取 stdout 与退出码。

## 数据持久化

- MySQL 数据: `mysql_data` 卷
- Redis 数据: `redis_data` 卷
- Nginx 日志: `nginx_logs` 卷
- 前端静态文件: `docker/html/` 目录
- 后端日志: `docker/app/logs/` 目录（容器内 uid 1000 需可写）
- 数据库备份: `docker/backups/` 目录（由 `docker/backup.sh` 生成，不入库）

## 注意事项

1. **数据库初始化**: MySQL 容器首次启动自动执行 `docker/mysql/init/feitwnd.sql`，无需手动导入；若需重置数据，删除 `mysql_data` 卷后重新启动
2. **敏感信息**: `.env` 文件包含敏感信息，请勿提交到版本控制（已加入 .gitignore）
3. **内存配置**: Dockerfile 中 JVM 堆内存设置为 `-Xmx1024m -Xms256m`（4GB 内存机器同时运行 MySQL/Redis/Nginx），可根据服务器配置调整
4. **安全建议**:
   - 修改默认端口（5922）
   - 使用强密码
   - 配置防火墙规则
   - 为 Redis 设置 `REDIS_PASSWORD`（见环境变量说明），避免同网段内被未授权访问
   - 生产环境在宿主机或云负载均衡上终结 TLS，并下发 HSTS（见上文第 7 步）
5. **前端 API 地址**: 确保前端构建时配置的 API 地址指向正确的后端地址
6. **AI 模块**: 默认镜像不含 AI 模块，启用方式见上文第 6 步；秘钥仅存于 `.env`，不会写入镜像

## 故障排查

### 后端启动失败

```bash
# 查看后端日志
docker compose logs backend

# 检查数据库连接
docker exec -it feitwnd-backend sh
# 在容器内: telnet mysql 3306
```

### Nginx 502 错误

```bash
# 检查后端是否运行
docker compose ps

# 检查 Nginx 配置
docker exec feitwnd-nginx nginx -t
```

### 数据库连接问题

```bash
# 检查 MySQL 是否就绪
docker compose ps

# 查看 MySQL 日志
docker compose logs mysql
```
