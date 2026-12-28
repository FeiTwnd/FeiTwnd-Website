<script setup>
import { ref, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getArticlePage, searchArticles } from '@/api/article'
import ArticleCard from '@/components/ArticleCard.vue'
import SidebarCard from '@/components/SidebarCard.vue'

const route = useRoute()
const router = useRouter()

const articles = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = 10
const loading = ref(false)
const searchKeyword = ref('')

let latestRequest = 0
const loadArticles = async () => {
  const requestId = ++latestRequest
  loading.value = true
  try {
    let res
    if (searchKeyword.value) {
      res = await searchArticles(searchKeyword.value, page.value, pageSize)
    } else {
      res = await getArticlePage(page.value, pageSize)
    }
    if (requestId !== latestRequest) return
    const d = res.data.data
    articles.value = d.records ?? []
    total.value = d.total ?? 0
  } catch {
    if (requestId !== latestRequest) return
    articles.value = []
    total.value = 0
  } finally {
    if (requestId === latestRequest) loading.value = false
  }
}

const handlePageChange = (p) => {
  page.value = p
  loadArticles()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

watch(
  () => route.query.search,
  (kw) => {
    searchKeyword.value = kw || ''
    page.value = 1
    loadArticles()
  }
)

onMounted(() => {
  searchKeyword.value = route.query.search || ''
  loadArticles()
})
</script>

<template>
  <div class="home-page">
    <div class="home-content">
      <!-- 左侧: 文章列表 -->
      <div class="article-col">
        <div v-if="searchKeyword" class="search-result-tip">
          <span
            >搜索: <strong>{{ searchKeyword }}</strong></span
          >
          <span class="search-count">{{ total }} 篇结果</span>
          <a class="clear-search" @click="router.push('/')">&times; 清除</a>
        </div>

        <div v-if="loading" class="loading-placeholder">
          <div v-for="i in 4" :key="i" class="skeleton-card">
            <div class="skeleton-cover" />
            <div class="skeleton-body">
              <div class="skeleton-line w60" />
              <div class="skeleton-line w90" />
              <div class="skeleton-line w40" />
            </div>
          </div>
        </div>

        <template v-else-if="articles.length">
          <ArticleCard v-for="a in articles" :key="a.id" :article="a" />
          <div v-if="total > pageSize" class="pagination-wrap">
            <el-pagination
              :current-page="page"
              :page-size="pageSize"
              :total="total"
              layout="prev, pager, next"
              background
              @current-change="handlePageChange"
            />
          </div>
        </template>

        <div v-else class="empty-tip">暂无文章</div>
      </div>

      <!-- 右侧: 侧边栏 -->
      <SidebarCard />
    </div>
  </div>
</template>

<style scoped>
.home-page {
  width: 100%;
}
.home-content {
  display: flex;
  gap: 24px;
  align-items: flex-start;
}
.article-col {
  flex: 1;
  min-width: 0;
}

/* 搜索提示 */
.search-result-tip {
  padding: 12px 16px;
  font-size: 14px;
  color: #606266;
  background: #fff;
  border-radius: 8px;
  border: 1px solid #ebeef5;
  margin-bottom: 16px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.search-count {
  color: var(--blog-text3);
  font-size: 13px;
}
.clear-search {
  color: #303133;
  cursor: pointer;
  font-weight: 600;
  margin-left: auto;
}

/* 骨架屏 */
@keyframes sk-shimmer {
  0% {
    background-position: -200% 0;
  }
  100% {
    background-position: 200% 0;
  }
}
.skeleton-card {
  display: flex;
  gap: 16px;
  padding: 20px;
  background: #fff;
  border-radius: 8px;
  margin-bottom: 20px;
  border: 1px solid #ebeef5;
}
.skeleton-cover {
  width: 200px;
  height: 130px;
  border-radius: 6px;
  flex-shrink: 0;
  background: linear-gradient(90deg, #ebeef5 25%, #f5f7fa 50%, #ebeef5 75%);
  background-size: 200% 100%;
  animation: sk-shimmer 1.5s ease-in-out infinite;
}
.skeleton-body {
  flex: 1;
}
.skeleton-line {
  height: 14px;
  border-radius: 4px;
  margin-bottom: 10px;
  background: linear-gradient(90deg, #ebeef5 25%, #f5f7fa 50%, #ebeef5 75%);
  background-size: 200% 100%;
  animation: sk-shimmer 1.5s ease-in-out infinite;
}
.w60 {
  width: 60%;
}
.w90 {
  width: 90%;
}
.w40 {
  width: 40%;
}

/* 分页 */
.pagination-wrap {
  margin-top: 20px;
  display: flex;
  justify-content: center;
}
.empty-tip {
  padding: 60px 0;
  text-align: center;
  color: var(--blog-text3);
  font-size: 14px;
  background: #fff;
  border-radius: 8px;
  border: 1px solid #ebeef5;
}

@media (max-width: 960px) {
  .home-content {
    flex-direction: column;
  }
}
@media (max-width: 600px) {
  .search-result-tip {
    font-size: 13px;
    padding: 10px 12px;
  }
  .skeleton-card {
    flex-direction: column;
  }
  .skeleton-cover {
    width: 100%;
    height: 160px;
  }
}
</style>
