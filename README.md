<p align="center">
  <img src="https://img.shields.io/badge/Spring%20Boot-3.5-green?style=flat-square&logo=springboot" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Java-21-orange?style=flat-square&logo=openjdk" alt="Java">
  <img src="https://img.shields.io/badge/Vue-3.5-brightgreen?style=flat-square&logo=vuedotjs" alt="Vue">
  <img src="https://img.shields.io/badge/Vite-7-blueviolet?style=flat-square&logo=vite" alt="Vite">
  <img src="https://img.shields.io/badge/MySQL-8.0-blue?style=flat-square&logo=mysql" alt="MySQL">
  <img src="https://img.shields.io/badge/Redis-7-red?style=flat-square&logo=redis" alt="Redis">
  <img src="https://img.shields.io/badge/Expo-57-black?style=flat-square&logo=expo" alt="Expo">
  <img src="https://img.shields.io/badge/license-MIT-blue?style=flat-square" alt="License">
</p>

# FeiTwnd — 个人全栈网站

一套基于 **Spring Boot 3 + Vue 3 + Expo (React Native)** 的个人网站全栈解决方案，包含博客、后台管理、个人主页、在线简历四个 Web 子站点、一个移动端管理 App，以及一个统一后端服务。

> 在线演示：[blog.feitwnd.cc](https://blog.feitwnd.cc) · [feitwnd.cc](https://feitwnd.cc) · [cv.feitwnd.cc](https://cv.feitwnd.cc)

---

## 功能特性

### 博客端 (Frontend-Blog)
- Markdown 文章渲染（md-editor-v3 预览，与管理端编辑效果一致）
- 文章分类 / 标签 / 归档 / 全文搜索
- 评论系统（嵌套回复、Markdown、悄悄话、邮件通知）
- emoji 表情选择器
- 留言板（独立于文章的留言系统）
- 友情链接
- 文章点赞
- 文章分享弹窗（展示标题/封面与二维码，可复制链接或直接复制二维码图片；二维码由后端按 slug 实时生成）
- RSS 订阅（XML Feed + 邮件推送）
- 自动目录提取（TOC）
- 暗黑模式（跟随系统 / 手动切换）
- 响应式设计（移动端适配）
- 访客指纹识别（无需登录即可评论/点赞；爬虫与内网请求不写入访客/浏览记录）
- 城市足迹地图（ECharts 中国地图，已访城市标记、点击查看城市图集）
- 城市图集页（胶片滚动动效、灯箱预览、移动端手动拖动）
- 首页背景音乐播放

### 管理端 (Frontend-Admin)
- 文章管理（Markdown 编辑器、封面上传、分类/标签管理）
- 评论 / 留言审核管理
- 友情链接管理
- emoji 表情选择器
- 音乐管理
- 城市足迹管理（已访城市标记、图集上传管理）
- 个人信息 / 社交媒体管理
- 访客统计 / 数据看板（ECharts，访客与浏览记录均支持按 IP 搜索）
- 系统配置（站点设置、关于页面、模块开关）
- 操作日志
- AI 摘要生成（可选扩展模块：写文章时可勾选，发布后异步调用大模型生成摘要并回填）

### 个人主页 (Frontend-Home)
- 个人信息展示
- 社交媒体链接
- 简洁大气的单页设计

### 在线简历 (Frontend-Cv)
- 教育 / 工作 / 项目经历展示
- 技能标签
- 响应式布局，适合分享

### 移动端管理 App (App)
- Expo (React Native) 移动端管理后台，与管理端共用后端接口
- 登录（用户名 + 密码 + 邮箱验证码）
- 数据看板（访问统计、趋势图、省份分布、热门文章 Top 10）
- 评论 / 留言待审核提醒（前台轮询 + 本地通知）
- 文章管理
- 个人信息 / 城市足迹管理
- 暗黑模式（跟随系统）

---

## 技术架构

```
┌─────────────────────────────────────────────────────────┐
│                      Nginx 反向代理                       │
│  blog.xxx.cc  home.xxx.cc  cv.xxx.cc  admin.xxx.cc      │
└────┬──────────────┬───────────┬──────────────┬──────────┘
     │              │           │              │
     ▼              ▼           ▼              ▼
 Frontend-Blog  Frontend-Home  Frontend-Cv  Frontend-Admin
 (Vue 3+Vite)  (Vue 3+Vite)  (Vue 3+Vite)  (Vue 3+Vite)
     │              │           │              │
     └──────────────┴───────────┴──────────────┘
                        │  /api
                        ▼
              ┌──────────────────┐
              │  Spring Boot 3   │
              │   (Backend)      │
              │   Port: 5922     │
              └───┬─────────┬────┘
                  │         │
          ┌───────┘         └────────┐
          ▼                          ▼
    ┌──────────┐              ┌──────────┐
    │  MySQL 8 │              │ Redis 7  │
    └──────────┘              └──────────┘
          │
    ┌─────┘
    ▼
 Aliyun OSS (图片/文件存储)
```

移动端管理 App（Expo/React Native）通过 HTTPS 调用后端 API（Nginx `api` 子域名反向代理），与四个 Web 子站共用同一套后端服务。

### 后端技术栈

| 技术 | 说明 |
|---|---|
| Spring Boot 3.5 | 应用框架 |
| Java 21 | 开发语言 |
| MyBatis + PageHelper | ORM + 分页 |
| MySQL 8 + Druid | 数据库 + 连接池 |
| Redis | 缓存 + Session |
| Spring Cache | 缓存抽象 |
| JWT (JJWT 0.12) | 认证授权 |
| Aliyun OSS SDK | 对象存储 |
| WebSocket | 实时通信（在线人数） |
| Bucket4j | 接口限流 |
| CommonMark + Jsoup | Markdown 解析 + HTML 清洗 |
| ZXing core | 生成文章分享二维码 |
| Thumbnailator + WebP | 图片压缩 |
| Spring Mail | 邮件发送 |

### 前端技术栈

| 技术 | 说明 |
|---|---|
| Vue 3.5 | 前端框架 |
| Vite 7 | 构建工具 |
| Vue Router 4 | 路由 |
| Pinia 3 + Persisted State | 状态管理 + 持久化 |
| Element Plus | UI 组件库 |
| md-editor-v3 | Markdown 编辑/预览 |
| ECharts | 数据可视化（管理端） |
| Axios | HTTP 客户端 |
| Sass | CSS 预处理器 |
| Expo (React Native) | 移动端管理 App 框架 |

---

## 项目结构

```
FeiTwnd/
├── Backend/                    # Spring Boot 后端
│   ├── FeiTwnd-common/         # 公共模块（工具类、常量、异常）
│   ├── FeiTwnd-pojo/           # 实体/DTO/VO
│   ├── FeiTwnd-extension-api/  # 扩展模块契约层（可插拔模块与主程序间的接口）
│   ├── FeiTwnd-ai/             # AI 摘要模块（可选，-Pwith-ai 构建时打包）
│   └── FeiTwnd-server/         # 主服务（Controller、Service、Mapper）
│       └── src/main/resources/
│           ├── application.yml.template      # 配置模板
│           ├── application-dev.yml.template   # 开发环境模板
│           ├── application-prod.yml.template  # 生产环境模板
│           ├── application-docker.yml         # Docker 环境配置
│           ├── database/feitwnd.sql           # 数据库建表脚本
│           └── mapper/                        # MyBatis XML
├── Frontend-Blog/              # 博客前端
├── Frontend-Admin/             # 管理后台前端
├── Frontend-Home/              # 个人主页前端
├── Frontend-Cv/                # 在线简历前端
└── App/                        # 移动端管理 App（Expo / React Native）
```

---

## 快速开始

### 环境要求

| 环境 | 版本要求 |
|---|---|
| JDK | 21+ |
| Maven | 3.9+ |
| Node.js | 20.19+ 或 22.12+ |
| pnpm | 9+ |
| MySQL | 8.0+ |
| Redis | 7+ |

### 1. 克隆项目

```bash
git clone https://github.com/FeiTwnd/FeiTwnd-Website.git
cd FeiTwnd
```

### 2. 初始化数据库

```bash
# 创建数据库并导入建表脚本
mysql -u root -p -e "CREATE DATABASE FeiTwnd DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
mysql -u root -p FeiTwnd < Backend/FeiTwnd-server/src/main/resources/database/feitwnd.sql
```

### 3. 配置后端

```bash
cd Backend/FeiTwnd-server/src/main/resources

# 从模板复制配置文件
cp application.yml.template application.yml
cp application-dev.yml.template application-dev.yml

# 编辑 application.yml，填入你的配置：
# - 数据库用户名/密码
# - Redis 密码
# - JWT 密钥
# - 阿里云 OSS 配置
# - QQ 邮箱 + 授权码
# - 网站地址
```

<details>
<summary>需要配置的项目清单</summary>

| 配置项 | 位置 | 说明 |
|---|---|---|
| `spring.datasource.password` | application.yml | MySQL 密码 |
| `feitwnd.redis.password` | application.yml | Redis 密码（无密码则留空） |
| `feitwnd.jwt.secret-key` | application.yml | JWT 签名密钥（随机字符串即可） |
| `feitwnd.alioss.*` | application.yml | 阿里云 OSS 配置 |
| `spring.mail.username` | application.yml | QQ 邮箱地址 |
| `spring.mail.password` | application.yml | QQ 邮箱授权码 |
| `feitwnd.email.personal` | application.yml | 发件人昵称 |
| `feitwnd.email.from` | application.yml | 发件人邮箱 |
| `feitwnd.email.admin-notify-to` | application.yml | 接收新评论和留言通知的站长邮箱 |
| `feitwnd.visitor.verify-code` | application.yml | 访客验证码 |
| `feitwnd.website.*` | application.yml | 网站标题和 4 个子站地址 |
| `feitwnd.jwt.ttl` | application-dev.yml | JWT 过期时间（毫秒） |
| `feitwnd.datasource.*` | application-dev.yml | 数据库连接信息 |
| `feitwnd.redis.*` | application-dev.yml | Redis 连接信息 |

</details>

### 4. 启动后端

```bash
cd Backend
mvn clean package -DskipTests
java -jar FeiTwnd-server/target/FeiTwnd-server-1.0-SNAPSHOT.jar --spring.profiles.active=dev
```

### 5. 启动前端（开发模式）

每个前端项目都可以独立启动：

```bash
# 博客端
cd Frontend-Blog
pnpm install
pnpm dev

# 管理端
cd Frontend-Admin
pnpm install
pnpm dev

# 主页
cd Frontend-Home
pnpm install
pnpm dev

# 简历
cd Frontend-Cv
pnpm install
pnpm dev
```

所有前端默认通过 Vite 代理将 `/api` 请求转发到 `http://localhost:5922`。

### 6. 访问

| 服务 | 地址 |
|---|---|
| 博客端 | http://localhost:5173 |
| 管理端 | http://localhost:5174 |
| 主页 | http://localhost:5175 |
| 简历 | http://localhost:5176 |

> 首次使用需要在数据库中创建管理员账号或访客账号（如果需要），然后在管理端配置个人信息等内容。

### 7. 移动端 App（可选）

`App/` 是移动端管理后台，与四个 Web 子站共用后端接口，通过 EAS 云端打包成 APK 安装到手机，不需要本地 Android 环境：

```bash
cd App
pnpm install
npx eas-cli build -p android --profile preview
```

详细的首次配置（EAS 项目关联、服务器地址、图标替换）见 [App/BUILD.md](App/BUILD.md)。

---

## 生产部署

> 已有环境升级请先阅读 [docs/upgrade-guide.md](docs/upgrade-guide.md)（数据库迁移、配置新增、Nginx 调整与行为变更）。

### 后端打包

```bash
cd Backend
mvn clean package -DskipTests
# 产出：FeiTwnd-server/target/FeiTwnd-server-1.0-SNAPSHOT.jar

# 使用生产环境配置启动
java -jar FeiTwnd-server-1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

### AI 摘要模块（可选扩展）

管理端写文章时可勾选"AI 生成摘要"，发布后后端异步调用大模型生成约 100 字摘要并回填，无需手动复制文章去网页版 AI。

该模块是**可插拔扩展**：默认构建不包含任何 AI 相关依赖（jar 体积不变），需要时以 `-Pwith-ai` 构建即可：

```bash
cd Backend
mvn clean package -DskipTests -Pwith-ai
```

> 重要：**打包是否包含 AI 模块由构建期的 Maven profile（`with-ai`）决定，与配置文件里的 `feitwnd.ai.enabled` 无关**——`enabled` 只控制运行时是否启用，改它不会改变 jar 体积。
>
> **使用 IDEA 打包**：打开右侧 Maven 面板，在 "Profiles" 分组里勾选 `with-ai`（等价于命令行 `-Pwith-ai`），点击刷新（Reload All Maven Projects）后重新打包即可；不勾选则产出不含 AI 的 jar。命令行与 IDEA 两种方式效果一致，二选一。

启用后需在配置文件（或环境变量）中填写模型参数，支持任意 OpenAI 兼容协议的服务（DeepSeek / 通义 / 智谱 / Kimi / OpenRouter / Ollama 等），切换模型厂商只需改配置：

```yaml
feitwnd:
  ai:
    enabled: true                          # 是否启用 AI 摘要生成
    base-url: https://api.deepseek.com/v1  # 模型接口地址（OpenAI 兼容协议）
    api-key: ${AI_API_KEY}                 # API 秘钥，通过环境变量注入，勿写死在 yml
    model-name: deepseek-chat              # 模型名称
    temperature: 0.3                       # 采样温度
    timeout-seconds: 180                   # 请求超时（秒）
```

> 各 AI 功能（摘要、后续的错别字修正等）的提示词存放在 ai 模块内部 `prompt` 包下的独立常量类（如 `FeiTwnd-ai/.../ai/prompt/ArticleSummaryPrompt.java`，一个功能一个常量类），不在 yml 中配置，新增功能时在模块内扩展即可。

使用说明：
- 管理端编辑页在"摘要"输入框下方出现"AI 生成摘要"开关；后端未打包该模块或未启用时，开关自动隐藏；
- 勾选后点击发布：发布接口正常返回，摘要异步生成回填，稍后刷新页面可见；
- 已有手写摘要时不触发 AI 生成，不会覆盖手动填写的内容；
- AI 服务不可用时只记录日志，不影响文章发布。

**AI 错别字 / 病句纠错**（与摘要同一可插拔模块，`-Pwith-ai` 构建后启用）：
- 编辑页顶部"返回"与"保存草稿"之间出现"AI 纠错"按钮（未打包或未启用时隐藏）；
- 点击后将当前文章 Markdown 发给 AI，弹窗内以红（删除 -）/绿（新增 +）逐行对比纠错前后的内容；
- 每个变更块可勾选：勾选 = 采纳 AI 修改，不勾选 = 保留原文；确认后整体替换编辑器内容；
- 提示词位于 ai 模块 `prompt` 包下的 `TypoCorrectionPrompt` 常量类。

### 前端打包

```bash
# 以博客端为例（其余三个同理）
cd Frontend-Blog
pnpm install
pnpm build
# 产出：dist/ 目录，部署到 Nginx 对应站点即可
```

> 前端构建产物使用**相对路径引用资源 + hash 路由**，部署到根路径或任意子路径（如 `/admin`、`/cv`）均无需重新构建或额外配置，直接将 `dist/` 放到 Nginx 站点目录即可。

### 移动端 App

App 通过 EAS 云端构建产出可直接安装的 APK，打包流程见 [App/BUILD.md](App/BUILD.md)。

### OSS 防盗刷配置

上传接口是写 OSS 的唯一入口，若 Bucket 公开读且缺少防护，拿到图片 URL 的人可直接刷流量产生费用。代码侧已内置防线：**扩展名白名单 + 单文件 60MB 上限 + 图片文件头魔数校验（只读头部不全图解码，兼容大尺寸相机原图）+ 上传接口全局限流 + 上传失败抛异常（不再返回假 URL）**。

> 单文件上限为 60MB（Spring `multipart.max-file-size` 需同步调大，见下方说明）：图片上传后服务端会压缩，OSS 落库的是压缩产物，不会显著放大存储。如仍不够可自行调大 `CommonServiceImpl.MAX_FILE_SIZE` 与 `spring.servlet.multipart.max-file-size`。

**推荐方案：CDN 私有回源**（能根治"一直访问刷流量"）——OSS Bucket 设为私有，对外统一走 CDN，浏览器只接触 CDN 域名、拿不到 OSS 直链，无 URL 可盗刷；配合 CDN 限速/Referer 后可进一步限制恶意刷量。操作步骤：

1. **开通并配置 CDN**：阿里云控制台 → CDN → 添加域名（如 `cdn.yourdomain.com`），源站选 OSS Bucket 并开启**私有回源**（回源时 CDN 自动签名，无需公开读）
2. **代码配置 CDN 域名**：在配置文件 `feitwnd.alioss.cdn-domain` 填 CDN 域名（如 `cdn.yourdomain.com`）。配置后**新上传**的文件返回 CDN URL 并入库，浏览器只走 CDN
3. **Bucket 读写权限设为"私有"**：OSS 控制台 → 权限管理 → 读写权限 → 私有
4. **CDN 防护**：CDN 控制台开启 Referer 防盗链（白名单填自己站点域名）+ 可设置单 IP 限速/带宽上限

> 切换 CDN 后**历史已入库的 OSS 直链 URL 不会自动改写**，Bucket 改私有后旧直链会 403，需要执行一次数据库前缀替换（对象 key 不变，CDN 回源自动签名）。完整可执行步骤与全部表/列的 SQL 见 [docs/oss-cdn-migration.md](docs/oss-cdn-migration.md)。

以下设置无论是否接 CDN 都建议配置：

- **费用阈值告警（最先做）**：阿里云控制台 → 费用与成本 → 阈值告警，设置日费用上限（如 10 元），超限短信+邮件提醒，可及时止损
- **RAM 子账号最小权限**：不要用主账号 AccessKey，创建 RAM 子账号并只授予该 Bucket 的 `oss:PutObject` 等必需权限，禁用 ListBucket/Delete 等敏感权限；AccessKey 泄露时到 RAM 控制台立即禁用
- 本项目上传接口仅限管理端登录后使用（JWT 拦截 + 全局限流），不存在访客匿名上传；若二改后开放了公开上传，务必改用 STS 临时凭证，切勿暴露长期 AccessKey

**低成本替代**：不接 CDN 时，保持 Bucket 公开读但配置 **Referer 防盗链**（OSS 控制台 → 传输管理 → 防盗链，白名单填自己站点域名）。注意 Referer 可被伪造绕过，仅适合个人小站低风险场景。

### 访客身份识别（无需登录）

访客身份采用服务端签发的匿名身份key，不依赖前端存储：

- 后端在首次记录访问时生成随机 `visitor_key`，通过 **HttpOnly 第一方 Cookie**（默认名 `feitwnd_visitor`，有效期 400 天）下发，浏览器自动携带，前端代码无需参与；
- 指纹不再作为访客身份，只用于两处兜底：请求不带 Cookie 时在同一指纹的短窗口（10 分钟）内沿用上一次分配的身份（覆盖禁用 Cookie 的浏览器）；以及认领历史数据；
- 爬虫（UA 命中 bot/spider/crawler 等）与内网、回环 IP 不写入访客表与浏览表。

多个子站（`blog` / `home` / `cv` 等）要共享同一个访客身份时，把身份 Cookie 作用域设置为顶级域名：

```yaml
feitwnd:
  visitor:
    cookie-name: feitwnd_visitor   # 身份Cookie名，一般不用改
    cookie-domain: .yourdomain.com # 留空=仅当前域名生效
    cookie-max-age-days: 400       # 有效期(天)，主流浏览器上限约400天
```

Docker 部署通过 `.env` 的 `VISITOR_COOKIE_DOMAIN` 配置。

> 存量库升级：本次更新把 `visitors.fingerprint` 的唯一索引改成了普通索引，并新增 `visitors.visitor_key`（唯一、可空）。已有环境需执行 `Backend/FeiTwnd-server/src/main/resources/database/migration/2026-09-10-visitor-identity.sql`；执行后老访客行保持原样，访客下次访问时自动认领并绑定身份key，历史浏览记录不受影响。
>
> 访客清空 Cookie、换浏览器或换设备后会形成新的访客身份（访客数可能多计一个），这是所有基于客户端标识的匿名统计方案的共同口径；浏览记录本身始终记录每次访问的真实 IP 与页面。

### 错误响应契约

后端是纯 API，**所有错误响应都是 JSON**（`Result` 结构：`code=0`、`msg` 为提示信息），不依赖客户端声明的 `Accept`：

- `GlobalExceptionHandler` 的每个处理方法都返回 `ResponseEntity` 并显式指定 `Content-Type: application/json`。Spring 只有在响应头 `Content-Type` 已是具体类型时才跳过与 `Accept` 的协商，否则客户端只发 `Accept: text/html`（扫描器与部分探针会这样发）时，错误处理器自身会协商失败：异常既写不出去、又被兜底分支记成 ERROR，最终转发到 `/error` 触发 `Circular view path` 自我转发；
- 状态码沿用原有契约：业务异常 HTTP 200 + `code=0`，令牌异常 401，封禁与游客只读 403，参数校验/约束类异常 400，方法不支持 405，路径不存在 404，未知异常 500；
- 接口**正常**返回时仍遵循标准内容协商，客户端声明不接受 JSON 会得到 `406` + JSON 错误体，而不是 500 或 Tomcat 的 HTML 错误页；
- `/error` 由 `JsonErrorController` 接管，容器级错误同样返回 JSON，不再解析视图。

### Nginx 配置参考

> 抗流量攻击（防盗刷 / CC / DDoS）的分层加固方案、Nginx 限速与真实 IP 还原配置见 [docs/anti-flood-hardening.md](docs/anti-flood-hardening.md)。

> 注意：上传大尺寸相机原图时，Nginx 请求体上限（`client_max_body_size`，http 层或站点层）需不小于 Spring 的 `multipart.max-file-size`（默认 60MB），否则图片会在 Nginx 层被直接 413 拒绝。

前端已内置**路径无关**部署能力（资源使用相对路径 + hash 路由），站点部署在根路径或任意子路径均可正常工作，Nginx 只需正确分发页面和 `/api` 请求即可。

以下为适配本项目部署结构的 HTTPS 完整配置（HTTP 强制跳转 HTTPS，示例域名 `www.example.com` 请替换为你的域名）：

```nginx
# 各站点启用 gzip 压缩（JS/CSS 传输体积约降 70%）
gzip on;
gzip_min_length 1k;
gzip_comp_level 6;
gzip_types text/plain text/css application/json application/javascript image/svg+xml application/xml;
gzip_vary on;

# 静态资源缓存策略（资源仍由各 location 分发，仅附加缓存头）
map $uri $cache_control {
    default "";
    ~*\.(js|css|png|jpg|jpeg|gif|webp|svg|ico|woff2?|eot|ttf)$ "public, max-age=604800";
}

# =============================================
# HTTP -> HTTPS 强制跳转
# =============================================
server {
    listen 80;
    server_name www.example.com;

    # ACME 证书签发校验（Let's Encrypt 等，可选）
    location /.well-known/acme-challenge/ {
        root /usr/share/nginx/html;
    }

    location / {
        return 301 https://$host$request_uri;
    }
}

# =============================================
# HTTPS 主配置
# =============================================
server {
    listen 443 ssl;
    http2 on;
    server_name www.example.com;

    # SSL 证书（换成你自己的证书路径）
    ssl_certificate     /etc/nginx/ssl/www.example.com/fullchain.pem;
    ssl_certificate_key /etc/nginx/ssl/www.example.com/privkey.pem;

    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_ciphers HIGH:!aNULL:!MD5;
    ssl_prefer_server_ciphers on;
    ssl_session_cache shared:SSL:10m;
    ssl_session_timeout 10m;

    access_log /var/log/nginx/www.example.com.access.log;
    error_log  /var/log/nginx/www.example.com.error.log;

    add_header Cache-Control $cache_control always;

    # 后端 API 反向代理
    location /api/ {
        proxy_pass http://127.0.0.1:5922/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    # WebSocket 支持（在线人数）
    location /api/ws/online {
        proxy_pass http://127.0.0.1:5922/ws/online;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
    }

    # 城市地图 GeoJSON 较大（约 6.4MB，gzip 后 1.4MB），长缓存避免重复下载
    location ~* /city/ {
        expires 30d;
        add_header Cache-Control "public, max-age=2592000, immutable";
    }

    # 博客端（/blog 子路径）
    location /blog {
        alias /usr/share/nginx/blog/;
        index index.html;
        try_files $uri $uri/ /blog/index.html;
    }

    # 管理端（/admin 子路径）
    location /admin {
        alias /usr/share/nginx/admin/;
        index index.html;
        try_files $uri $uri/ /admin/index.html;
    }

    # 简历端（/cv 子路径）
    location /cv {
        alias /usr/share/nginx/cv/;
        index index.html;
        try_files $uri $uri/ /cv/index.html;
    }

    # 个人主页（/ 根路径）
    location / {
        root /usr/share/nginx/html;
        index index.html;
        try_files $uri $uri/ /index.html;
    }

    error_page 500 502 503 504 /50x.html;
    location = /50x.html {
        root /usr/share/nginx/html;
    }
}
```

> 说明：
> - 部署结构与上面对应：主页 `/usr/share/nginx/html/`、博客 `/usr/share/nginx/blog/`、管理端 `/usr/share/nginx/admin/`、简历 `/usr/share/nginx/cv/`；
> - 子路径站点（`/blog`、`/admin`、`/cv`）必须使用 `alias` 指向站点目录（不能用 `root`，否则路径会多一层子目录导致白屏），并将 `try_files` 的兜底改为 `/xxx/index.html`；
> - 前端产物（`dist/`）直接放入对应站点目录即可，无需为每个子站额外配置资源路径，相对路径 + hash 路由会自动适配部署位置；
> - 证书申请完成后替换 `ssl_certificate` / `ssl_certificate_key` 路径，然后执行 `nginx -s reload` 生效。

> 若启用 Brotli（比 gzip 再省约 20%），安装 `ngx_brotli` 模块后加 `brotli on; brotli_types text/css application/javascript ...;` 即可。`index.html` 本身**不要**加长缓存（需始终回源拿最新入口）。

---

## Docker 部署

项目支持 Docker 容器化部署。

```bash
# 构建并启动所有服务
docker compose up -d --build

# 查看服务状态
docker compose ps

# 查看日志
docker compose logs -f
```

> Docker 镜像基于 `eclipse-temurin:21-jre-alpine` 运行后端，前端通过 Nginx 容器托管。**完整的 Docker 部署步骤（环境变量、数据库自动初始化、前端静态文件、HTTPS 等）见 [docker/README.md](docker/README.md)。**

如需在 Docker 部署中启用 AI 摘要模块，在 `.env` 文件中设置 `AI_ENABLED=true` 并填写 `AI_API_KEY` 等参数后重新构建镜像即可（默认不打包 AI 模块）。

---

## 效果预览


| 博客首页 | 文章详情 |
|:---:|:---:|
| ![博客首页](screenshots/blog-home.png) | ![文章详情](screenshots/blog-article.png) |

| 管理后台 | 暗黑模式 |
|:---:|:---:|
| ![管理后台](screenshots/admin-dashboard.png) | ![暗黑模式](screenshots/blog-dark.png) |


---

## 贡献

欢迎提交 Issue 和 Pull Request！详见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 交流与联系

有问题、建议或想一起交流的，欢迎联系：

- QQ：822824739
- 交流群：1104658479

## 开源协议

本项目采用 [MIT](LICENSE) 协议开源。

## Star History

如果这个项目对你有帮助，欢迎 Star 支持一下！
