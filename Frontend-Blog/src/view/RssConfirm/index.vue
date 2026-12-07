<script setup>
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { confirmSubscription } from '@/api/rss'

const route = useRoute()
/** 确认状态：loading 确认中 / success 已生效 / failed 链接无效或过期 */
const status = ref('loading')

onMounted(async () => {
  const token = typeof route.query.token === 'string' ? route.query.token : ''
  if (!token) {
    status.value = 'failed'
    return
  }
  try {
    await confirmSubscription(token)
    status.value = 'success'
  } catch {
    // 错误提示由响应拦截器统一处理
    status.value = 'failed'
  }
})
</script>

<template>
  <div class="confirm-page">
    <div class="confirm-content">
      <template v-if="status === 'loading'">
        <p class="confirm-title">正在确认订阅...</p>
      </template>
      <template v-else-if="status === 'success'">
        <p class="confirm-title">订阅成功</p>
        <p class="confirm-desc">之后有新文章发布时，会通过邮件通知您</p>
        <router-link to="/" class="confirm-btn">返回首页</router-link>
      </template>
      <template v-else>
        <p class="confirm-title">确认失败</p>
        <p class="confirm-desc">确认链接无效或已过期，请回到博客重新订阅</p>
        <router-link to="/" class="confirm-btn">返回首页</router-link>
      </template>
    </div>
  </div>
</template>

<style scoped>
.confirm-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--blog-bg, #fafafa);
  font-family: var(
    --blog-sans,
    -apple-system,
    BlinkMacSystemFont,
    'Segoe UI',
    Roboto,
    sans-serif
  );
}
.confirm-content {
  text-align: center;
  padding: 40px 24px;
}
.confirm-title {
  font-size: 22px;
  font-weight: 600;
  color: var(--blog-text, #303133);
  margin: 0 0 8px;
}
.confirm-desc {
  font-size: 14px;
  color: var(--blog-text3, #909399);
  margin: 0 0 32px;
}
.confirm-btn {
  display: inline-block;
  padding: 10px 32px;
  font-size: 14px;
  color: #fff;
  background: var(--blog-text, #303133);
  border-radius: 6px;
  text-decoration: none;
  font-weight: 500;
  transition: background 0.2s;
}
.confirm-btn:hover {
  background: #000;
}
</style>
