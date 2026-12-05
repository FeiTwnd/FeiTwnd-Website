#!/usr/bin/env bash
# FeiTwnd 后端启动脚本：注入 AI 秘钥后以 dev profile 启动
# 用法：./start-backend.sh   （重复执行会先停掉旧进程）
set -euo pipefail
cd "$(dirname "$0")"

JAR=FeiTwnd-server/target/FeiTwnd-server-1.0-SNAPSHOT.jar
[ -f "$JAR" ] || { echo "jar 不存在，请先 mvn clean package -DskipTests -Pwith-ai"; exit 1; }

# 加载秘钥（文件不入库，见 ai.env）
if [ -f ai.env ]; then
  set -a; source ./ai.env; set +a
fi

# 停掉已在运行的旧实例（按 jar 名匹配，避免误杀其他 java 进程）
OLD_PID=$(pgrep -f "java -jar ${JAR}" || true)
if [ -n "$OLD_PID" ]; then
  echo "停止旧进程: $OLD_PID"
  kill $OLD_PID
  for i in $(seq 1 10); do pgrep -f "java -jar ${JAR}" >/dev/null || break; sleep 1; done
  pgrep -f "java -jar ${JAR}" >/dev/null && kill -9 $OLD_PID || true
fi

nohup java -jar "$JAR" --spring.profiles.active=dev >> nohup.out 2>&1 &
echo "后端已启动 pid=$!，日志: Backend/nohup.out"