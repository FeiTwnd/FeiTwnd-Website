# 兜底 server：必须放在最前，作为 80 端口的 default_server
# 未匹配到任何 server_name 的请求（如直接以 IP 访问、或伪造 Host 头探测）直接断开连接，
# 避免 Host 头攻击、默认站点信息泄露与扫描器探测
server {
    listen 80 default_server;
    server_name _;
    return 444;
}

# 主站: feitwnd.cc
server {
    listen 80;
    server_name feitwnd.cc;

    root /var/www/feitwnd.cc/html;
    index index.html;

    # 安全响应头（HSTS 仅在 HTTPS 站点生效，纯 HTTP 访问浏览器会忽略该头；
    # 若在宿主机/云负载均衡终结 TLS，也应由该层下发 HSTS）
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "SAMEORIGIN" always;
    add_header Referrer-Policy "strict-origin-when-cross-origin" always;
    add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;

    # 前端静态文件
    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源缓存：带 hash 的文件名可长期缓存
    # 注意：本块自带 add_header，会中断 server 级安全头的继承，故需重复声明
    location ~* \.(css|js|png|jpg|jpeg|gif|ico|svg|woff|woff2|ttf|eot|webp|avif|mp4|webm)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # 入口 HTML 禁止缓存，避免发版后仍通过旧 index.html 引用已删除的旧资源
    location = /index.html {
        add_header Cache-Control "no-store" always;
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # API代理
    location /api/ {
        proxy_pass http://feitwnd_backend/;
        proxy_set_header Host $host;
        # 清空客户端可伪造的 CDN 头，后端只信任 Nginx 注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # 启用 HTTP/1.1 并清空 Connection 头，upstream 中的 keepalive 32 才会真正复用长连接
        proxy_http_version 1.1;
        proxy_set_header Connection "";

        proxy_connect_timeout 30s;
        proxy_send_timeout 30s;
        # AI 摘要等长耗时接口与大文件上传需要更长的读超时，与后端 180s 级别耗时对齐
        proxy_read_timeout 300s;
    }
}

# 博客站: blog.feitwnd.cc
server {
    listen 80;
    server_name blog.feitwnd.cc;

    root /var/www/blog.feitwnd.cc/html;
    index index.html;

    # 安全响应头（HSTS 仅在 HTTPS 站点生效，纯 HTTP 访问浏览器会忽略该头；
    # 若在宿主机/云负载均衡终结 TLS，也应由该层下发 HSTS）
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "SAMEORIGIN" always;
    add_header Referrer-Policy "strict-origin-when-cross-origin" always;
    add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;

    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源缓存：带 hash 的文件名可长期缓存
    # 注意：本块自带 add_header，会中断 server 级安全头的继承，故需重复声明
    location ~* \.(css|js|png|jpg|jpeg|gif|ico|svg|woff|woff2|ttf|eot|webp|avif|mp4|webm)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # 入口 HTML 禁止缓存，避免发版后仍通过旧 index.html 引用已删除的旧资源
    location = /index.html {
        add_header Cache-Control "no-store" always;
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # WebSocket代理
    location /api/ws/ {
        proxy_pass http://feitwnd_backend/ws/;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        # 清空客户端可伪造的 CDN 头，后端只信任 Nginx 注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        proxy_read_timeout 3600s;
        proxy_connect_timeout 60s;
        proxy_buffering off;
    }

    location /api/ {
        proxy_pass http://feitwnd_backend/;
        proxy_set_header Host $host;
        # 清空客户端可伪造的 CDN 头，后端只信任 Nginx 注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # 启用 HTTP/1.1 并清空 Connection 头，upstream 中的 keepalive 32 才会真正复用长连接
        proxy_http_version 1.1;
        proxy_set_header Connection "";

        proxy_connect_timeout 30s;
        proxy_send_timeout 30s;
        # AI 摘要等长耗时接口与大文件上传需要更长的读超时，与后端 180s 级别耗时对齐
        proxy_read_timeout 300s;
    }
}

# 简历站: cv.feitwnd.cc
server {
    listen 80;
    server_name cv.feitwnd.cc;

    root /var/www/cv.feitwnd.cc/html;
    index index.html;

    # 安全响应头（HSTS 仅在 HTTPS 站点生效，纯 HTTP 访问浏览器会忽略该头；
    # 若在宿主机/云负载均衡终结 TLS，也应由该层下发 HSTS）
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "SAMEORIGIN" always;
    add_header Referrer-Policy "strict-origin-when-cross-origin" always;
    add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;

    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源缓存：带 hash 的文件名可长期缓存
    # 注意：本块自带 add_header，会中断 server 级安全头的继承，故需重复声明
    location ~* \.(css|js|png|jpg|jpeg|gif|ico|svg|woff|woff2|ttf|eot|webp|avif|mp4|webm)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # 入口 HTML 禁止缓存，避免发版后仍通过旧 index.html 引用已删除的旧资源
    location = /index.html {
        add_header Cache-Control "no-store" always;
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    location /api/ {
        proxy_pass http://feitwnd_backend/;
        proxy_set_header Host $host;
        # 清空客户端可伪造的 CDN 头，后端只信任 Nginx 注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # 启用 HTTP/1.1 并清空 Connection 头，upstream 中的 keepalive 32 才会真正复用长连接
        proxy_http_version 1.1;
        proxy_set_header Connection "";

        proxy_connect_timeout 30s;
        proxy_send_timeout 30s;
        # AI 摘要等长耗时接口与大文件上传需要更长的读超时，与后端 180s 级别耗时对齐
        proxy_read_timeout 300s;
    }
}

# 管理后台: admin.feitwnd.cc
server {
    listen 80;
    server_name admin.feitwnd.cc;

    root /var/www/admin.feitwnd.cc/html;
    index index.html;

    # 安全响应头（HSTS 仅在 HTTPS 站点生效，纯 HTTP 访问浏览器会忽略该头；
    # 若在宿主机/云负载均衡终结 TLS，也应由该层下发 HSTS）
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "SAMEORIGIN" always;
    add_header Referrer-Policy "strict-origin-when-cross-origin" always;
    add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;

    location / {
        try_files $uri $uri/ /index.html;
    }

    # 静态资源缓存：带 hash 的文件名可长期缓存
    # 注意：本块自带 add_header，会中断 server 级安全头的继承，故需重复声明
    location ~* \.(css|js|png|jpg|jpeg|gif|ico|svg|woff|woff2|ttf|eot|webp|avif|mp4|webm)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    # 入口 HTML 禁止缓存，避免发版后仍通过旧 index.html 引用已删除的旧资源
    location = /index.html {
        add_header Cache-Control "no-store" always;
        add_header X-Content-Type-Options "nosniff" always;
        add_header X-Frame-Options "SAMEORIGIN" always;
        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
        add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;
    }

    location /api/ {
        proxy_pass http://feitwnd_backend/;
        proxy_set_header Host $host;
        # 清空客户端可伪造的 CDN 头，后端只信任 Nginx 注入的 X-Real-IP
        proxy_set_header CF-Connecting-IP "";
        proxy_set_header True-Client-IP "";
        proxy_set_header Ali-CDN-Real-IP "";
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # 启用 HTTP/1.1 并清空 Connection 头，upstream 中的 keepalive 32 才会真正复用长连接
        proxy_http_version 1.1;
        proxy_set_header Connection "";

        proxy_connect_timeout 30s;
        proxy_send_timeout 30s;
        # AI 摘要等长耗时接口与大文件上传需要更长的读超时，与后端 180s 级别耗时对齐
        proxy_read_timeout 300s;
    }
}
