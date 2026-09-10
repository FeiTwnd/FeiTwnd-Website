# 站点抗流量攻击加固指南（防盗刷 / CC / DDoS）

"丢包"本身不是攻击类型，而是结果：带宽被打满、连接数被占满、或内核表（conntrack）被打满时，正常请求的包会被直接丢弃，表现为站点变慢、超时、打不开。本文按"攻击发生在哪一层"给出可执行的加固方案，适用于本项目（Spring Boot 后端 + Nginx 静态前端 + 阿里云 OSS/CDN）的部署形态。

---

## 一、先分清三种典型攻击

| 类型 | 特征 | 典型表现 | 主要防线 |
|---|---|---|---|
| 网络层流量型 | UDP flood、SYN flood、NTP/DNS 反射放大 | 带宽瞬间打满、丢包、整机不可达 | 云厂商 DDoS 防护、CDN、隐藏源站 |
| 应用层 CC / HTTP flood | 大量"看起来正常"的 HTTP 请求（高频刷静态文件、刷接口） | 出网流量暴涨、Nginx/后端连接数高、429 与 200 混合 | CDN 频控、Nginx 限速、封禁、费用告警 |
| 连接 / 资源耗尽 | Slowloris 慢速攻击、半开连接、上传大文件 | 连接数打满、worker 占满、内存/磁盘异常 | 超时收敛、限制连接数、请求体上限、内核调优 |

判断顺序建议：先看云控制台有没有 DDoS 封堵记录（网络层）→ 再看 Nginx 日志里 429/高频 IP/异常 UA（应用层）→ 再看连接数与内核表（资源耗尽）。

---

## 二、第 0 层：隐藏源站（性价比最高）

攻击者能直连源站 IP 时，前面所有防护都可以绕过。务必做到：

1. 域名全部解析到 CDN / WAF，不直接解析到源站 IP；
2. 源站安全组只放行 CDN 回源 IP 段与自己的运维 IP，其余全部拒绝；
3. 源站 Nginx 再加一层 allow/deny 兜底（与安全组双保险）：

```nginx
# 只允许 CDN 回源网段访问（网段以各云厂商控制台公布为准，需定期更新）
allow 100.64.0.0/10;
allow 203.0.113.0/24;   # 示例，替换为真实回源段
deny all;
```

4. 排查真实 IP 是否已泄露：历史 DNS 记录、证书透明日志（crt.sh）、邮件头、扫描器指纹、老站点的 A 记录；确认泄露且无法收口时考虑更换 IP。

## 三、第 1 层：云厂商网络层防护

- **腾讯云**：云服务器默认带 DDoS 基础防护（有免费额度，超过阈值会触发黑洞封堵，具体额度以控制台为准）。首先要做的是：打开 DDoS 防护控制台确认防护状态与封堵阈值，并配置攻击告警通知，避免"被打进黑洞后才知道"。
- 免费额度被打满时，按需购买高防 IP / 高防包，把域名解析切到高防；固定小带宽（如 5Mbps）在流量型攻击面前基本必被打满，只能靠外层扛。
- 安全组最小化：只开 80/443，SSH 限制来源 IP；不需要的端口一律关闭；云防火墙可再加连接数与频率限制。

## 四、第 2 层：CDN / WAF（对付 CC 最有效）

CDN 不只是加速，它本身就是一层大带宽缓冲与过滤层。建议主站、API 域名都接入 CDN，并开启：

- **访问频次控制 / 单 IP 限速**：按 IP 或 URL 维度限制 QPS（这是对付"低频刷文件"的关键，单纯 Referer 与 Nginx burst 挡不住）；
- **Referer 防盗链**：白名单填自己的域名，注意攻击者可伪装 Referer，不能作为唯一防线；
- **IP / UA 黑名单、区域封禁**：把已知恶意 IP 段与异常 UA 直接拒绝；
- **带宽 / 流量阈值告警与封顶**：把损失控制在可预期范围；
- 需要更强防护时叠加 WAF（CC 防护、Bot 管理、人机校验）或安全加速类产品。

源站侧配合：开启私有回源鉴权/回源校验头，防止伪造回源请求绕过 CDN。

## 五、第 3 层：Nginx（源站最后一道，必须配置）

### 5.1 先解决真实 IP（接入 CDN 后必须做）

接入 CDN 后，Nginx 看到的 `$remote_addr` 是 CDN 节点 IP。不还原真实 IP，限速会误伤所有用户，封禁也封不到攻击者：

```nginx
# http 层：CDN 回源网段（以云厂商公布为准）
set_real_ip_from 100.64.0.0/10;
real_ip_header X-Forwarded-For;
real_ip_recursive on;
```

同时后端 `IpUtil` 需要能拿到真实 IP：本项目已支持 `X-Real-IP` / `X-Forwarded-For`，但**请求头可伪造**，因此后端只应信任由自家 Nginx 写入的值（见第六节安全建议）。

### 5.2 限速与限连接

```nginx
# http 层：按 IP 限速/限连接（静态资源与 API 分开，API 更严）
limit_req_zone  $binary_remote_addr zone=perip_static:10m rate=30r/s;
limit_req_zone  $binary_remote_addr zone=perip_api:10m    rate=10r/s;
limit_conn_zone $binary_remote_addr zone=conn_perip:10m;
limit_req_status 429;
limit_conn_status 429;

server {
    # 静态资源：允许小突发，但不要给太大 burst，burst 会被"低频穿插"穿透
    location ~* \.(js|css|png|jpg|jpeg|gif|webp|svg|woff2?|ttf)$ {
        limit_req  zone=perip_static burst=10 nodelay;
        limit_conn conn_perip 20;
        expires 1y;
        add_header Cache-Control "public, max-age=31536000, immutable";
    }

    # API：更严格
    location /api/ {
        limit_req  zone=perip_api burst=5 nodelay;
        limit_conn conn_perip 10;
        proxy_pass http://127.0.0.1:5922/;
        # 清空客户端可伪造的 CDN 头，后端只信任下面注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_read_timeout 300s;   # AI 等长耗时接口
    }
}
```

> 注意：`burst` 是"突发额度"，攻击者可以用低频请求持续贴着额度穿行（本项目曾遇到：约每 200 个请求穿插 5 个 200）。因此 burst 不宜过大，真正兜底靠 CDN 频控 + 费用告警 + 自动封禁。

### 5.3 超时与请求体上限（防慢速与资源耗尽）

```nginx
client_header_timeout 10s;
client_body_timeout   10s;
send_timeout          15s;
keepalive_timeout     30s;
client_max_body_size  100m;   # 与后端 multipart 上限对齐（注意预留封装开销）
reset_timedout_connection on;
```

### 5.4 其他收口

```nginx
# 未知 Host 直接断开，避免 Host 头攻击与缓存投毒
server {
    listen 80 default_server;
    server_name _;
    return 444;
}

# 只允许必要的请求方法
if ($request_method !~ ^(GET|POST|PUT|DELETE|OPTIONS)$) { return 405; }

# 屏蔽常见扫描路径（如把 l 写成 1 的 /b1og 之类）
location ~* ^/(b1og|wp-admin|\.env|\.git) { return 444; }
```

HTTPS 站点还应补安全响应头：`Strict-Transport-Security`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy: strict-origin-when-cross-origin`。

## 六、第 4 层：自动封禁（fail2ban / ipset）

限速只能削峰，持续攻击需要自动封 IP：

- 思路：Nginx 访问日志里统计"单位时间内 429/请求数超阈值的 IP"→ 写入 ipset → nftables/iptables drop；
- 常用工具：`fail2ban`（配合 nginx 日志正则）或自写脚本 + `ipset`；
- 若站点已接 CDN，**优先在 CDN/WAF 控制台封禁**（在源站封 CDN 节点没有意义），源站封禁用于直连场景。

## 七、第 5 层：系统与内核

```ini
# /etc/sysctl.d/99-anti-flood.conf
net.core.somaxconn = 32768
net.ipv4.tcp_max_syn_backlog = 8192
net.ipv4.tcp_syncookies = 1
net.ipv4.tcp_fin_timeout = 15
net.ipv4.tcp_tw_reuse = 1
net.netfilter.nf_conntrack_max = 262144     # conntrack 打满也会表现为丢包
```

注意：内核调优只对连接/半连接类攻击有效；**带宽型攻击打满出口时无解**，只能靠云防护与更大带宽。

## 八、第 6 层：应用侧（本项目已有与待补）

已有：上传三层校验与限流、访客记录爬虫/内网过滤、登录与评论/留言/点赞/订阅限流（Bucket4j 本地令牌桶）、验证码机制。

建议补强：

1. **限流被绕过的两个口子**：后端直接暴露端口时请求头可伪造，IP 维度限流可被绕过；后端只应信任自家反代写入的真实 IP，并且不要把后端端口发布到公网。
2. **限流响应改为 429**：当前限流/封禁异常返回 HTTP 200 + 业务错误码，不利于日志统计、自动化封禁与 CDN 联动。
3. **昂贵接口单独限流**：AI 纠错、上传、导出等要有更严的独立配额与并发上限。
4. **验证码/邮件接口防轰炸**：验证码维度必须绑定账号，避免全局 key 被抢占或跨账号利用。
5. **费用与资源告警**：CDN/OSS 费用阈值、服务器带宽、磁盘、证书到期，统一通知渠道；这是"被刷"时最快止损手段。
6. **应急开关**：准备一份可快速执行的清单——切高防、CDN 全站缓存、临时关闭评论/留言/订阅等写接口、封禁 IP 段。

## 九、日常巡检清单

- 云控制台：DDoS 防护状态、封堵记录、CDN/WAF 频控规则是否生效；
- Nginx：429/499/5xx 比例、Top IP、Top URL、异常 UA；
- 系统：带宽曲线、连接数、conntrack 使用率、磁盘与内存；
- 费用：OSS/CDN 流量与费用是否异常抬升（建议设 10 元级阈值告警）。
