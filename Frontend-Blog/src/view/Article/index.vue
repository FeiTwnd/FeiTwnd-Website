<script setup>
import { ref, inject, onMounted, watch, computed, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { useVisitorStore, useBlogStore, useThemeStore } from '@/stores'
import { getArticleBySlug, getArticleQrCodeUrl } from '@/api/article'
import {
  getCommentTree,
  submitComment,
  editComment,
  deleteComment
} from '@/api/comment'
import { likeArticle, unlikeArticle, hasLiked } from '@/api/like'
import { generateCaptcha } from '@/api/captcha'
import TableOfContents from '@/components/TableOfContents.vue'
import EmojiPicker from '@/components/EmojiPicker.vue'
import { MdPreview } from 'md-editor-v3'
import 'md-editor-v3/lib/preview.css'

const route = useRoute()
const visitorStore = useVisitorStore()
const blogStore = useBlogStore()
const themeStore = useThemeStore()
const { articleCover, articleTitle, articleMeta } = inject('setHero')

/* MdPreview 暗黑模式适配 */
const previewTheme = computed(() => {
  if (themeStore.mode === 'dark') return 'dark'
  if (themeStore.mode === 'light') return 'light'
  return window.matchMedia('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light'
})

const article = ref(null)
const loading = ref(true)
const liked = ref(false)
const liking = ref(false)

/* 评论 */
const comments = ref([])
const commentForm = ref({
  nickname: '',
  emailOrQq: '',
  content: '',
  captchaAnswer: '',
  isSecret: false,
  isNotice: true,
  isMarkdown: true
})
const replyTarget = ref(null)
const submitting = ref(false)
const editingId = ref(null)
const editContent = ref('')
const commentTextareaRef = ref(null)

/* 插入 emoji 到评论文本框光标位置 */
const insertCommentEmoji = (char) => {
  const ta = commentTextareaRef.value
  if (!ta) {
    commentForm.value.content += char
    return
  }
  const start = ta.selectionStart
  const end = ta.selectionEnd
  const val = commentForm.value.content
  commentForm.value.content = val.slice(0, start) + char + val.slice(end)
  nextTick(() => {
    const pos = start + char.length
    ta.setSelectionRange(pos, pos)
    ta.focus()
  })
}

/* 验证码 */
const captcha = ref({ captchaId: '', question: '' })
const captchaHover = ref(false)
const captchaFocus = ref(false)
const loadCaptcha = async () => {
  try {
    const res = await generateCaptcha()
    captcha.value = res.data.data
  } catch {
    /* ignore */
  }
}

const loadArticle = async (slug) => {
  loading.value = true
  try {
    const res = await getArticleBySlug(slug)
    article.value = res.data.data
    document.title = `${article.value.title} - FeiTwnd`
    // 更新 Hero
    articleTitle.value = article.value.title
    articleCover.value = article.value.coverImage || ''
    const items = []
    if (article.value.publishTime)
      items.push({
        icon: 'icon-time',
        text: article.value.publishTime.slice(0, 16).replace('T', ' ')
      })
    if (article.value.viewCount != null)
      items.push({ icon: 'icon-eye', text: `${article.value.viewCount} 浏览` })
    if (article.value.commentCount != null)
      items.push({
        icon: 'icon-pinglun',
        text: `${article.value.commentCount} 评论`
      })
    if (article.value.categoryName)
      items.push({ icon: 'icon-folder', text: article.value.categoryName })
    if (article.value.wordCount)
      items.push({
        icon: 'icon-guidang',
        text: `${article.value.wordCount} 字`
      })
    if (article.value.readingTime)
      items.push({
        icon: 'icon-time',
        text: `${article.value.readingTime} 分钟`
      })
    articleMeta.value = items
    loadComments()
    checkLike()
    loadCaptcha()
  } catch {
    article.value = null
  } finally {
    loading.value = false
  }
}

const loadComments = async () => {
  if (!article.value) return
  try {
    const res = await getCommentTree(article.value.id, visitorStore.visitorId)
    comments.value = res.data.data ?? []
  } catch {
    comments.value = []
  }
}

const checkLike = async () => {
  if (!article.value || !visitorStore.visitorId) return
  try {
    const res = await hasLiked(
      article.value.id,
      visitorStore.visitorToken,
      visitorStore.fingerprint
    )
    liked.value = res.data.data === true
  } catch {
    liked.value = false
  }
}

const toggleLike = async () => {
  if (!visitorStore.visitorId || liking.value) return
  liking.value = true
  try {
    if (liked.value) {
      await unlikeArticle(
        article.value.id,
        visitorStore.visitorToken,
        visitorStore.fingerprint
      )
      liked.value = false
      article.value.likeCount = Math.max(0, (article.value.likeCount ?? 1) - 1)
    } else {
      await likeArticle(
        article.value.id,
        visitorStore.visitorToken,
        visitorStore.fingerprint
      )
      liked.value = true
      article.value.likeCount = (article.value.likeCount ?? 0) + 1
    }
  } finally {
    liking.value = false
  }
}

/* 评论操作 */
const handleSubmitComment = async () => {
  const nick = commentForm.value.nickname.trim() || visitorStore.nickname
  const content = commentForm.value.content.trim()
  if (!nick || !content) {
    ElMessage.warning('请填写昵称和内容')
    return
  }
  // 验证码基础校验（实际验证在服务端）
  const answer = parseInt(commentForm.value.captchaAnswer, 10)
  if (isNaN(answer)) {
    ElMessage.warning('请输入正确的验证码')
    loadCaptcha()
    return
  }
  submitting.value = true
  try {
    const payload = {
      articleId: article.value.id,
      rootId: replyTarget.value?.rootId ?? replyTarget.value?.id ?? null,
      parentId: replyTarget.value?.id ?? null,
      parentNickname: replyTarget.value?.nickname ?? null,
      content: content,
      nickname: nick,
      visitorId: visitorStore.visitorId,
      emailOrQq: commentForm.value.emailOrQq || '',
      isMarkdown: commentForm.value.isMarkdown ? 1 : 0,
      isSecret: commentForm.value.isSecret ? 1 : 0,
      isNotice: commentForm.value.isNotice ? 1 : 0,
      captchaId: captcha.value.captchaId,
      captchaAnswer: answer
    }
    await submitComment(
      payload,
      visitorStore.visitorToken,
      visitorStore.fingerprint
    )
    visitorStore.nickname = nick
    if (commentForm.value.emailOrQq)
      visitorStore.email = commentForm.value.emailOrQq
    commentForm.value = {
      nickname: nick,
      emailOrQq: commentForm.value.emailOrQq,
      content: '',
      captchaAnswer: '',
      isSecret: false,
      isNotice: true,
      isMarkdown: true
    }
    replyTarget.value = null
    ElMessage.success('评论成功，审核通过后将展示')
    loadComments()
    loadCaptcha()
  } finally {
    submitting.value = false
  }
}

const startReply = (c) => {
  replyTarget.value = c
  commentForm.value.nickname = visitorStore.nickname
  commentForm.value.emailOrQq = visitorStore.email
}
const cancelReply = () => {
  replyTarget.value = null
}

const startEdit = (c) => {
  editingId.value = c.id
  editContent.value = c.content ?? c.contentHtml?.replace(/<[^>]+>/g, '') ?? ''
}
const doEdit = async (c) => {
  if (!editContent.value.trim()) return
  try {
    await editComment(
      {
        id: c.id,
        visitorId: visitorStore.visitorId,
        content: editContent.value.trim(),
        isMarkdown: c.isMarkdown ?? 0
      },
      visitorStore.visitorToken,
      visitorStore.fingerprint
    )
    editingId.value = null
    ElMessage.success('修改成功')
    loadComments()
  } catch {
    // 错误提示由响应拦截器统一处理
  }
}
const doDelete = async (c) => {
  try {
    await ElMessageBox.confirm('确定删除这条评论？', '提示', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return // 用户取消
  }
  try {
    await deleteComment(
      c.id,
      visitorStore.visitorToken,
      visitorStore.fingerprint
    )
    ElMessage.success('删除成功')
    loadComments()
  } catch {
    // 错误提示由响应拦截器统一处理
  }
}

const fmtDate = (d) => (d ? d.slice(0, 16).replace('T', ' ') : '')
const isOwn = (c) => c.visitorId && c.visitorId === visitorStore.visitorId

/* 头像：博主回复用个人信息头像，其余用服务端下发的QQ头像（仅填QQ号或QQ邮箱的评论有值） */
const getAvatarUrl = (c) => {
  if (c.isAdminReply && blogStore.personalInfo?.avatar) {
    return blogStore.personalInfo.avatar
  }
  return c.avatar || ''
}
const getInitial = (name) => (name ? name.charAt(0).toUpperCase() : '?')

/* ===== 分享弹窗 =====
   分享链接固定为当前文章页地址；二维码由后端按 slug 生成，前端只负责展示与复制 */
const shareVisible = ref(false)
const qrCopying = ref(false)
const shareUrl = computed(() => window.location.origin + route.path)
const shareQrUrl = computed(() => getArticleQrCodeUrl(route.params.slug))

const openShare = () => {
  shareVisible.value = true
}

/** 复制文章链接 */
const copyShareUrl = async () => {
  try {
    await navigator.clipboard.writeText(shareUrl.value)
    ElMessage.success('链接已复制')
  } catch {
    ElMessage.error('复制失败，请手动选中链接复制')
  }
}

/** 下载二维码图片：剪贴板写图片不受支持时作为兜底 */
const downloadQrImage = () => {
  const safeTitle = (article.value?.title || '文章').replace(
    /[\\/:*?"<>|]/g,
    '-'
  )
  const a = document.createElement('a')
  a.href = shareQrUrl.value
  a.download = `${safeTitle}-二维码.png`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
}

/** 点击二维码复制图片；浏览器不支持写图片到剪贴板时退化为下载 */
const copyQrImage = async () => {
  if (qrCopying.value) return
  if (typeof ClipboardItem === 'undefined' || !navigator.clipboard?.write) {
    downloadQrImage()
    ElMessage.warning('当前浏览器不支持复制图片，已改为下载')
    return
  }
  qrCopying.value = true
  try {
    const res = await fetch(shareQrUrl.value)
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    await navigator.clipboard.write([
      new ClipboardItem({ 'image/png': await res.blob() })
    ])
    ElMessage.success('二维码已复制')
  } catch {
    // 复制失败可能是权限或浏览器能力问题，下载一份同样能让用户拿去分享
    downloadQrImage()
    ElMessage.warning('复制图片失败，已改为下载')
  } finally {
    qrCopying.value = false
  }
}

const flatCommentCount = computed(() => {
  let count = 0
  const walk = (list) => {
    list.forEach((c) => {
      count++
      if (c.children?.length) walk(c.children)
    })
  }
  walk(comments.value)
  return count
})

/* 目录是否存在 */
const hasToc = computed(() =>
  /<h[1-4]\b/i.test(article.value?.contentHtml || '')
)

/* 文章内容：优先 MdPreview（需要 contentMarkdown），否则回退 v-html */
const hasMarkdown = computed(() => !!article.value?.contentMarkdown?.trim())
const lazyContentHtml = computed(() => {
  if (!article.value?.contentHtml) return ''
  return article.value.contentHtml.replace(
    /<img(?!\s+loading=)/gi,
    '<img loading="lazy"'
  )
})

watch(
  () => route.params.slug,
  (slug) => {
    if (slug) loadArticle(slug)
  }
)

onMounted(() => {
  commentForm.value.nickname = visitorStore.nickname
  commentForm.value.emailOrQq = visitorStore.email
  loadArticle(route.params.slug)
})
</script>

<template>
  <div class="article-page">
    <div v-if="loading" class="loading-wrap">
      <div
        class="skeleton-line w60"
        style="height: 28px; margin-bottom: 16px"
      />
      <div class="skeleton-line w40" style="margin-bottom: 24px" />
      <div v-for="i in 6" :key="i" class="skeleton-line w90" />
    </div>

    <template v-else-if="article">
      <div class="article-layout" :class="{ centered: !hasToc }">
        <!-- 左侧: 文章内容 -->
        <div class="article-main">
          <div class="article-card">
            <!-- 文章概要 -->
            <div v-if="article.summary" class="article-summary-block">
              <i class="iconfont icon-guidang" />
              <div class="summary-main">
                <p>{{ article.summary }}</p>
                <div class="summary-ai-tip">
                  <i class="iconfont icon-zhinengyouhua" />
                  <span>该文章摘要由AI生成</span>
                </div>
              </div>
            </div>

            <!-- 正文 -->
            <div class="article-content">
              <!-- 正文用 MdPreview 渲染 Markdown：代码高亮、语言标签、复制代码按钮、代码折叠都由
                   该组件生成；服务端 contentHtml 里只有裸的 pre/code，没有 md-editor-code 结构，
                   改用它代码块会退化成无高亮的纯色块。
                   文章正文仅管理端可写入，服务端仍会重新生成净化后的 contentHtml 供 RSS 等消费方 -->
              <MdPreview
                v-if="hasMarkdown"
                editorId="blog-article-preview"
                :modelValue="article.contentMarkdown"
                previewTheme="github"
                :theme="previewTheme"
                codeTheme="atom"
                class="md-preview-fill"
              />
              <!-- 兜底：旧数据可能只存了 HTML 正文而没有 Markdown 源，此时渲染服务端净化后的 HTML -->
              <div v-else v-html="lazyContentHtml" class="fallback-content" />
            </div>

            <!-- 点赞 + 转发 -->
            <div class="article-actions-inline">
              <button
                class="action-icon"
                :class="{ liked }"
                @click="toggleLike"
                title="点赞"
              >
                <i class="iconfont icon-dianzan" />
                <span>{{ article.likeCount ?? 0 }}</span>
              </button>
              <button class="action-icon" @click="openShare" title="分享">
                <i class="iconfont icon-zhuanfa" />
              </button>
            </div>

            <!-- 上下篇 -->
            <div
              v-if="article.prevArticle || article.nextArticle"
              class="article-nav"
            >
              <router-link
                v-if="article.prevArticle"
                :to="`/article/${article.prevArticle.slug}`"
                class="nav-prev"
              >
                <i class="iconfont icon-arrow-left" />
                <span>{{ article.prevArticle.title }}</span>
              </router-link>
              <div v-else />
              <router-link
                v-if="article.nextArticle"
                :to="`/article/${article.nextArticle.slug}`"
                class="nav-next"
              >
                <span>{{ article.nextArticle.title }}</span>
                <i class="iconfont icon-arrow-right" />
              </router-link>
            </div>
          </div>

          <!-- 相关文章 -->
          <div v-if="article.relatedArticles?.length" class="related-card">
            <h3 class="section-title">相关文章</h3>
            <ul class="related-list">
              <li v-for="r in article.relatedArticles" :key="r.id">
                <router-link :to="`/article/${r.slug}`">{{
                  r.title
                }}</router-link>
              </li>
            </ul>
          </div>

          <!-- 评论区 -->
          <div class="comment-card">
            <h3 class="section-title">
              <i class="iconfont icon-pinglun" /> 评论 ({{ flatCommentCount }})
            </h3>

            <div class="comment-form">
              <div v-if="replyTarget" class="reply-hint">
                回复 <strong>{{ replyTarget.nickname }}</strong>
                <a class="cancel-reply" @click="cancelReply">&times;</a>
              </div>
              <textarea
                ref="commentTextareaRef"
                v-model="commentForm.content"
                placeholder="写下你的想法..."
                class="form-textarea"
                rows="4"
              />
              <div class="form-row">
                <div class="input-with-icon">
                  <i class="iconfont icon-user input-icon" />
                  <input
                    v-model="commentForm.nickname"
                    placeholder="昵称 *"
                    class="form-input"
                  />
                </div>
                <div class="input-with-icon">
                  <i class="iconfont icon-youxiang input-icon" />
                  <input
                    v-model="commentForm.emailOrQq"
                    placeholder="邮箱/QQ号"
                    class="form-input"
                  />
                </div>
                <div
                  class="input-with-icon captcha-wrap"
                  @mouseenter="captchaHover = true"
                  @mouseleave="captchaHover = false"
                >
                  <i class="iconfont icon-lock input-icon" />
                  <input
                    v-model="commentForm.captchaAnswer"
                    placeholder="验证码"
                    class="form-input"
                    @focus="captchaFocus = true"
                    @blur="captchaFocus = false"
                  />
                  <span
                    v-show="(captchaHover || captchaFocus) && captcha.question"
                    class="captcha-tip"
                  >
                    {{ captcha.question }}
                  </span>
                  <span
                    class="captcha-refresh"
                    @click="loadCaptcha"
                    title="换一题"
                    >↻</span
                  >
                </div>
              </div>
              <div class="form-options">
                <label class="option-check">
                  <input type="checkbox" v-model="commentForm.isSecret" />
                  悄悄话
                </label>
                <label class="option-check">
                  <input type="checkbox" v-model="commentForm.isNotice" />
                  邮件提醒
                </label>
                <label class="option-check">
                  <input type="checkbox" v-model="commentForm.isMarkdown" />
                  Markdown
                </label>
                <div class="form-actions">
                  <EmojiPicker @select="insertCommentEmoji" />
                  <button
                    class="form-submit"
                    :disabled="submitting"
                    @click="handleSubmitComment"
                  >
                    {{ submitting ? '提交中...' : '发表评论' }}
                  </button>
                </div>
              </div>
            </div>

            <!-- 评论树 -->
            <div class="comment-tree">
              <template v-for="c in comments" :key="c.id">
                <div class="comment-item">
                  <div class="c-avatar">
                    <img
                      v-if="getAvatarUrl(c)"
                      :src="getAvatarUrl(c)"
                      class="c-avatar-img"
                      loading="lazy"
                    />
                    <span v-else class="c-avatar-letter">{{
                      getInitial(c.nickname)
                    }}</span>
                  </div>
                  <div class="c-main">
                    <div class="c-head">
                      <span class="c-nick">{{ c.nickname }}</span>
                      <span v-if="c.isAdminReply" class="c-badge">博主</span>
                      <span v-if="c.isApproved === 0" class="c-pending"
                        >未审核</span
                      >
                      <span class="c-meta-item"
                        ><svg
                          class="c-meta-icon"
                          viewBox="0 0 24 24"
                          fill="none"
                          stroke="currentColor"
                          stroke-width="2"
                        >
                          <path
                            d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0118 0z"
                          />
                          <circle cx="12" cy="10" r="3" /></svg
                        >{{ c.location }}</span
                      >
                      <span class="c-meta-item"
                        ><svg
                          class="c-meta-icon"
                          viewBox="0 0 24 24"
                          fill="none"
                          stroke="currentColor"
                          stroke-width="2"
                        >
                          <rect width="20" height="14" x="2" y="3" rx="2" />
                          <path d="M8 21h8M12 17v4" /></svg
                        >{{
                          c.userAgentOs && c.userAgentOs !== 'Unknown'
                            ? c.userAgentOs
                            : '未知'
                        }}</span
                      >
                      <span class="c-meta-item"
                        ><svg
                          class="c-meta-icon"
                          viewBox="0 0 24 24"
                          fill="none"
                          stroke="currentColor"
                          stroke-width="2"
                        >
                          <circle cx="12" cy="12" r="10" />
                          <circle cx="12" cy="12" r="4" />
                          <path
                            d="M21.17 8H2.83M21.17 16H2.83M12 2a15.3 15.3 0 014 10 15.3 15.3 0 01-4 10 15.3 15.3 0 01-4-10 15.3 15.3 0 014-10z"
                          /></svg
                        >{{
                          c.userAgentBrowser && c.userAgentBrowser !== 'Unknown'
                            ? c.userAgentBrowser
                            : '未知'
                        }}</span
                      >
                      <span class="c-date">{{ fmtDate(c.createTime) }}</span>
                    </div>
                    <div v-if="editingId === c.id" class="c-edit-wrap">
                      <input v-model="editContent" class="form-input" />
                      <button class="inline-btn" @click="doEdit(c)">
                        保存
                      </button>
                      <button class="inline-btn" @click="editingId = null">
                        取消
                      </button>
                    </div>
                    <div v-else class="c-body" v-html="c.contentHtml" />
                    <div class="c-footer">
                      <div class="c-actions">
                        <a @click="startReply(c)">回复</a>
                        <template v-if="isOwn(c)">
                          <a @click="startEdit(c)">编辑</a>
                          <a class="danger" @click="doDelete(c)">删除</a>
                        </template>
                      </div>
                    </div>

                    <!-- 子评论 -->
                    <div v-if="c.children?.length" class="comment-children">
                      <div
                        v-for="child in c.children"
                        :key="child.id"
                        class="comment-item child"
                      >
                        <div class="c-avatar c-avatar-sm">
                          <img
                            v-if="getAvatarUrl(child)"
                            :src="getAvatarUrl(child)"
                            class="c-avatar-img"
                            loading="lazy"
                          />
                          <span v-else class="c-avatar-letter">{{
                            getInitial(child.nickname)
                          }}</span>
                        </div>
                        <div class="c-main">
                          <div class="c-head">
                            <span class="c-nick">{{ child.nickname }}</span>
                            <span v-if="child.isAdminReply" class="c-badge"
                              >博主</span
                            >
                            <span v-if="child.parentNickname" class="c-reply-to"
                              ><i class="iconfont icon-zhuanfa reply-icon" />
                              {{ child.parentNickname }}</span
                            >
                            <span
                              v-if="child.isApproved === 0"
                              class="c-pending"
                              >未审核</span
                            >
                            <span class="c-meta-item"
                              ><svg
                                class="c-meta-icon"
                                viewBox="0 0 24 24"
                                fill="none"
                                stroke="currentColor"
                                stroke-width="2"
                              >
                                <path
                                  d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0118 0z"
                                />
                                <circle cx="12" cy="10" r="3" /></svg
                              >{{ child.location }}</span
                            >
                            <span class="c-meta-item"
                              ><svg
                                class="c-meta-icon"
                                viewBox="0 0 24 24"
                                fill="none"
                                stroke="currentColor"
                                stroke-width="2"
                              >
                                <rect
                                  width="20"
                                  height="14"
                                  x="2"
                                  y="3"
                                  rx="2"
                                />
                                <path d="M8 21h8M12 17v4" /></svg
                              >{{
                                child.userAgentOs &&
                                child.userAgentOs !== 'Unknown'
                                  ? child.userAgentOs
                                  : '未知'
                              }}</span
                            >
                            <span class="c-meta-item"
                              ><svg
                                class="c-meta-icon"
                                viewBox="0 0 24 24"
                                fill="none"
                                stroke="currentColor"
                                stroke-width="2"
                              >
                                <circle cx="12" cy="12" r="10" />
                                <circle cx="12" cy="12" r="4" />
                                <path
                                  d="M21.17 8H2.83M21.17 16H2.83M12 2a15.3 15.3 0 014 10 15.3 15.3 0 01-4 10 15.3 15.3 0 01-4-10 15.3 15.3 0 014-10z"
                                /></svg
                              >{{
                                child.userAgentBrowser &&
                                child.userAgentBrowser !== 'Unknown'
                                  ? child.userAgentBrowser
                                  : '未知'
                              }}</span
                            >
                            <span class="c-date">{{
                              fmtDate(child.createTime)
                            }}</span>
                          </div>
                          <div
                            v-if="editingId === child.id"
                            class="c-edit-wrap"
                          >
                            <input v-model="editContent" class="form-input" />
                            <button class="inline-btn" @click="doEdit(child)">
                              保存
                            </button>
                            <button
                              class="inline-btn"
                              @click="editingId = null"
                            >
                              取消
                            </button>
                          </div>
                          <div
                            v-else
                            class="c-body"
                            v-html="child.contentHtml"
                          />
                          <div class="c-footer">
                            <div class="c-actions">
                              <a @click="startReply(child)">回复</a>
                              <template v-if="isOwn(child)">
                                <a @click="startEdit(child)">编辑</a>
                                <a class="danger" @click="doDelete(child)"
                                  >删除</a
                                >
                              </template>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </div>
                </div>
              </template>
              <div v-if="!comments.length" class="empty-comment">
                暂无评论，来抢沙发
              </div>
            </div>
          </div>
        </div>

        <!-- 右侧: 目录 -->
        <aside v-if="hasToc" class="article-sidebar">
          <TableOfContents
            :content-html="article.contentMarkdown || article.contentHtml"
          />
        </aside>
      </div>
    </template>

    <div v-else class="not-found">文章不存在</div>

    <!-- 分享弹窗：先让用户看到要分享的标题、博客名与封面，再选择复制链接或复制二维码 -->
    <el-dialog
      v-model="shareVisible"
      title="分享文章"
      width="620px"
      :append-to-body="true"
      class="share-dialog"
    >
      <div class="share-body">
        <div class="share-preview">
          <img
            v-if="article?.coverImage"
            :src="article.coverImage"
            class="share-cover"
            alt="文章封面"
          />
          <div class="share-preview-text">
            <span class="share-site">FeiTwnd's Blog</span>
            <h3 class="share-title">{{ article?.title }}</h3>
            <p class="share-desc">扫码打开文章，或复制下方链接分享给朋友</p>
          </div>
        </div>

        <button
          type="button"
          class="share-qr"
          :class="{ copying: qrCopying }"
          title="点击复制二维码图片"
          @click="copyQrImage"
        >
          <img :src="shareQrUrl" class="share-qr-img" alt="分享二维码" />
          <span class="share-qr-tip">{{
            qrCopying ? '复制中...' : '点击复制二维码'
          }}</span>
        </button>
      </div>

      <div class="share-link-row">
        <input
          class="share-link-input"
          :value="shareUrl"
          readonly
          @focus="$event.target.select()"
        />
        <button class="share-copy-btn" @click="copyShareUrl">复制链接</button>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.article-page {
  width: 100%;
}

.loading-wrap {
  padding: 20px 0;
}
@keyframes sk-shimmer {
  0% {
    background-position: -200% 0;
  }
  100% {
    background-position: 200% 0;
  }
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
.w40 {
  width: 40%;
}
.w90 {
  width: 90%;
}

/* 双栏布局 */
.article-layout {
  display: flex;
  gap: 24px;
  align-items: flex-start;
}
.article-layout.centered .article-main {
  max-width: 800px;
  margin: 0 auto;
}
.article-main {
  flex: 1;
  min-width: 0;
}
.article-sidebar {
  width: 260px;
  flex-shrink: 0;
  position: sticky;
  top: 74px;
}

/* 卡片 */
.article-card,
.related-card,
.comment-card {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.04);
  border: 1px solid #ebeef5;
  padding: 28px;
  margin-bottom: 16px;
}

/* 文章概要 */
.article-summary-block {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  padding: 16px 20px;
  background: var(--blog-hover, #f5f7fa);
  border-radius: 6px;
  border-left: 3px solid var(--blog-text, #303133);
  margin-bottom: 24px;
  font-size: 14px;
  color: var(--blog-text2, #606266);
  line-height: 1.7;
}
.article-summary-block .iconfont {
  font-size: 16px;
  color: var(--blog-text3, #909399);
  margin-top: 2px;
  flex-shrink: 0;
}
.article-summary-block p {
  margin: 0;
}
.summary-main {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
}
.summary-main p {
  margin: 0;
}
.summary-ai-tip {
  display: inline-flex;
  align-items: center;
  align-self: flex-end;
  gap: 4px;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1;
  color: var(--blog-text3, #909399);
  white-space: nowrap;
}
.summary-ai-tip .iconfont {
  font-size: 15px;
  margin-top: 0;
  line-height: 1;
}

.article-content {
  word-break: break-word;
}

.article-content :deep(.md-editor) {
  background: transparent !important;
  border: none;
}
.article-content :deep(.md-editor-preview-wrapper) {
  padding: 0;
}
.article-content :deep(.md-editor-preview) {
  font-size: clamp(16px, 1.5vw, 16.5px);
  line-height: 1.9;
  color: var(--blog-text, #333);
}

.article-content :deep(table) {
  display: block;
  max-width: 100%;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
}

/* 图片圆角 */
.article-content :deep(img) {
  max-width: 100%;
  border-radius: 6px;
  margin: 8px 0;
}
/* 回退 v-html 用的极简样式 */
.fallback-content {
  font-size: clamp(16px, 1.5vw, 16.5px);
  line-height: 1.9;
  color: var(--blog-text, #333);
}
.fallback-content :deep(h1),
.fallback-content :deep(h2),
.fallback-content :deep(h3),
.fallback-content :deep(h4) {
  color: var(--blog-text, #303133);
  margin: 28px 0 12px;
  font-weight: 700;
}
.fallback-content :deep(pre) {
  background: #282c34;
  color: #abb2bf;
  padding: 16px;
  border-radius: 6px;
  overflow-x: auto;
  margin: 14px 0;
  font-size: 13.5px;
  line-height: 1.6;
}
.fallback-content :deep(pre code) {
  background: none;
  padding: 0;
  color: inherit;
}
.fallback-content :deep(code) {
  background: #f5f7fa;
  padding: 2px 5px;
  border-radius: 3px;
  font-size: 14px;
}
.fallback-content :deep(img) {
  max-width: 100%;
  border-radius: 6px;
  margin: 8px 0;
}
.fallback-content :deep(blockquote) {
  margin: 14px 0;
  padding: 10px 16px;
  border-left: 3px solid #303133;
  background: #f5f7fa;
  color: #606266;
}
.fallback-content :deep(table) {
  width: 100%;
  border-collapse: collapse;
  margin: 14px 0;
  font-size: 14px;
}
.fallback-content :deep(th),
.fallback-content :deep(td) {
  border: 1px solid #e4e7ed;
  padding: 8px 12px;
  text-align: left;
}
.fallback-content :deep(th) {
  background: #f5f7fa;
  font-weight: 600;
}

/* 点赞+转发 */
.article-actions-inline {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px solid #ebeef5;
}
.action-icon {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  background: none;
  border: none;
  cursor: pointer;
  font-size: 13px;
  color: var(--blog-text3);
  padding: 4px 8px;
  border-radius: 4px;
  font-family: inherit;
  transition:
    color 0.15s,
    background 0.15s;
}
.action-icon:hover {
  color: #303133;
  background: #f5f7fa;
}
.action-icon.liked {
  color: #303133;
}
.action-icon .iconfont {
  font-size: 16px;
}

/* 上下篇 */
.article-nav {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  margin-top: 20px;
  padding-top: 20px;
  border-top: 1px solid #ebeef5;
  font-size: 14px;
}
.nav-prev,
.nav-next {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #606266;
  text-decoration: none;
  max-width: 48%;
  transition: color 0.15s;
}
.nav-prev:hover,
.nav-next:hover {
  color: #303133;
}
.nav-next {
  margin-left: auto;
  text-align: right;
}

/* 相关文章 */
.section-title {
  font-size: 16px;
  font-weight: 700;
  margin: 0 0 14px;
  color: #303133;
  display: flex;
  align-items: center;
  gap: 6px;
}
.section-title .iconfont {
  font-size: 16px;
}
.related-list {
  list-style: none;
  padding: 0;
  margin: 0;
}
.related-list li {
  padding: 6px 0;
  border-bottom: 1px dashed #ebeef5;
  font-size: 14px;
}
.related-list a {
  color: #606266;
  text-decoration: none;
}
.related-list a:hover {
  color: #303133;
}

/* 评论表单 */
.comment-form {
  margin-bottom: 24px;
}
.reply-hint {
  font-size: 13px;
  color: #606266;
  margin-bottom: 8px;
  padding: 8px 12px;
  background: #f5f7fa;
  border-radius: 6px;
}
.cancel-reply {
  cursor: pointer;
  margin-left: 6px;
  color: var(--blog-text3);
  font-size: 16px;
}
.form-row {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
}
.input-with-icon {
  flex: 1;
  position: relative;
  display: flex;
  align-items: center;
}
.input-icon {
  position: absolute;
  left: 10px;
  font-size: 14px;
  color: #c0c4cc;
  pointer-events: none;
  z-index: 1;
}
.input-with-icon .form-input {
  padding-left: 32px;
  width: 100%;
}
.captcha-wrap {
  min-width: 0;
}
.captcha-refresh {
  position: absolute;
  right: 8px;
  font-size: 16px;
  color: var(--blog-text3);
  cursor: pointer;
  user-select: none;
  transition: color 0.15s;
}
.captcha-refresh:hover {
  color: #303133;
}
.captcha-tip {
  position: absolute;
  top: -28px;
  left: 32px;
  font-size: 12px;
  color: #303133;
  background: #fff;
  padding: 2px 10px;
  border-radius: 4px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.12);
  border: 1px solid #ebeef5;
  white-space: nowrap;
  z-index: 10;
  pointer-events: none;
  font-weight: 600;
}
.form-input {
  flex: 1;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 8px 12px;
  font-size: 13px;
  outline: none;
  font-family: inherit;
  background: #fff;
  box-sizing: border-box;
}
.form-input:focus {
  border-color: #303133;
}
.form-textarea {
  width: 100%;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 10px 12px;
  font-size: 13px;
  resize: vertical;
  outline: none;
  font-family: inherit;
  margin-bottom: 8px;
  box-sizing: border-box;
  background: #fff;
}
.form-textarea:focus {
  border-color: #303133;
}
.form-options {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.form-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}
.option-check {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: #606266;
  cursor: pointer;
}
.option-check input[type='checkbox'] {
  accent-color: #303133;
}
.form-submit {
  background: #303133;
  color: #fff;
  border: none;
  padding: 8px 24px;
  font-size: 13px;
  cursor: pointer;
  border-radius: 6px;
  font-family: inherit;
  margin-left: auto;
  transition: background 0.15s;
}
.form-submit:hover {
  background: #000;
}
.form-submit:disabled {
  opacity: 0.5;
}

/* 评论树 */
.comment-tree {
  margin-top: 4px;
}
.comment-item {
  display: flex;
  gap: 12px;
  padding: 16px 0;
  border-bottom: 1px solid #ebeef5;
}
.comment-item.child {
  padding: 12px 0;
  border-bottom: 1px dashed #ebeef5;
}
.comment-children {
  margin-top: 8px;
  padding-left: 4px;
  border-left: 2px solid #ebeef5;
}

/* 头像 */
.c-avatar {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
}
.c-avatar-sm {
  width: 32px;
  height: 32px;
}
.c-avatar-img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  border: 2px solid #ebeef5;
}
.c-avatar-letter {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  border-radius: 50%;
  background: #e4e7ed;
  color: #606266;
  font-size: 16px;
  font-weight: 700;
  font-family: var(--blog-serif);
  user-select: none;
}
.c-avatar-sm .c-avatar-letter {
  font-size: 13px;
}

.c-main {
  flex: 1;
  min-width: 0;
}
.c-head {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.c-nick {
  font-size: 14px;
  font-weight: 700;
  color: #303133;
}
.c-badge {
  font-size: 10px;
  background: #303133;
  color: #fff;
  padding: 1px 5px;
  border-radius: 3px;
  font-weight: 600;
}
.c-reply-to {
  font-size: 12px;
  color: var(--blog-text3);
}
.c-pending {
  font-size: 10px;
  color: #e6a23c;
  background: #fdf6ec;
  padding: 1px 6px;
  border-radius: 3px;
  font-weight: 500;
}
.reply-icon {
  display: inline-block;
  transform: scaleX(-1);
  font-size: 12px;
}

/* 元信息（位置、系统、浏览器）— 与昵称同行 */
.c-meta-item {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 12px;
  color: #b0b4bb;
}
.c-meta-icon {
  width: 13px;
  height: 13px;
  flex-shrink: 0;
}

.c-body {
  font-size: 14px;
  color: #444;
  line-height: 1.65;
}
.c-body :deep(p) {
  margin: 4px 0;
}
.c-body :deep(pre) {
  background: #282c34;
  color: #abb2bf;
  padding: 12px 16px;
  border-radius: 6px;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  margin: 8px 0;
  font-size: 13px;
  line-height: 1.5;
}
.c-body :deep(pre code) {
  background: none;
  padding: 0;
  color: inherit;
  font-size: inherit;
}
.c-body :deep(code) {
  background: #f5f7fa;
  padding: 2px 5px;
  border-radius: 3px;
  font-size: 13px;
  color: #476582;
}
.c-body :deep(blockquote) {
  margin: 8px 0;
  padding: 6px 12px;
  border-left: 3px solid #dcdfe6;
  background: #f5f7fa;
  color: #606266;
}
.c-body :deep(ul),
.c-body :deep(ol) {
  padding-left: 20px;
  margin: 4px 0;
}
.c-body :deep(a) {
  color: #409eff;
  text-decoration: none;
}
.c-body :deep(a:hover) {
  text-decoration: underline;
}
.c-body :deep(h1),
.c-body :deep(h2),
.c-body :deep(h3),
.c-body :deep(h4) {
  margin: 8px 0 4px;
  font-weight: 600;
  color: #303133;
}
.c-body :deep(h1) {
  font-size: 18px;
}
.c-body :deep(h2) {
  font-size: 16px;
}
.c-body :deep(h3) {
  font-size: 15px;
}
.c-body :deep(img) {
  max-width: 100%;
  border-radius: 4px;
}

.c-date {
  font-size: 12px;
  color: #c0c4cc;
  margin-left: auto;
  flex-shrink: 0;
}
/* 底部：hover操作在右下角 */
.c-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 4px;
}
.c-actions {
  display: flex;
  gap: 10px;
  opacity: 0;
  transition: opacity 0.15s;
}
.comment-item:hover .c-actions {
  opacity: 1;
}
.c-actions a {
  font-size: 12px;
  color: var(--blog-text3);
  cursor: pointer;
  text-decoration: none;
}
.c-actions a:hover {
  color: #303133;
}
.c-actions a.danger:hover {
  color: #c00;
}
.c-edit-wrap {
  display: flex;
  gap: 6px;
  align-items: center;
  margin: 4px 0;
}
.inline-btn {
  background: none;
  border: 1px solid #e4e7ed;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
  border-radius: 4px;
  font-family: inherit;
}
.inline-btn:hover {
  border-color: #303133;
}
.empty-comment {
  padding: 32px 0;
  text-align: center;
  color: var(--blog-text3);
  font-size: 14px;
}
.not-found {
  padding: 80px 0;
  text-align: center;
  color: var(--blog-text3);
  font-size: 16px;
}

/* ===== 分享弹窗 ===== */
.share-body {
  display: flex;
  align-items: stretch;
  gap: 20px;
}
.share-preview {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px;
  border: 1px solid var(--blog-border-light);
  border-radius: 10px;
  background: var(--blog-bg);
}
.share-cover {
  flex-shrink: 0;
  width: 96px;
  height: 96px;
  object-fit: cover;
  border-radius: 8px;
  background: var(--blog-hover);
}
.share-preview-text {
  min-width: 0;
}
.share-site {
  font-size: 12px;
  color: var(--blog-text3);
}
.share-title {
  margin: 6px 0 8px;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
  color: var(--blog-text);
  /* 标题最多两行，避免长标题把封面卡片撑得过高 */
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.share-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--blog-text2);
}
.share-qr {
  flex-shrink: 0;
  width: 168px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px;
  border: 1px dashed var(--blog-border);
  border-radius: 10px;
  /* 二维码必须白底黑码，暗色主题下也不跟随页面变暗，否则扫码识别率会下降 */
  background: #fff;
  cursor: pointer;
  transition: border-color 0.2s;
}
.share-qr:hover {
  border-color: var(--blog-text2);
}
.share-qr.copying {
  opacity: 0.7;
  cursor: progress;
}
.share-qr-img {
  display: block;
  width: 132px;
  height: 132px;
}
.share-qr-tip {
  font-size: 12px;
  color: #606266;
}
.share-link-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 18px;
}
.share-link-input {
  flex: 1;
  min-width: 0;
  height: 34px;
  padding: 0 12px;
  box-sizing: border-box;
  border: 1px solid var(--blog-border);
  border-radius: 6px;
  background: var(--blog-bg);
  color: var(--blog-text);
  font-family: inherit;
  font-size: 13px;
  outline: none;
}
.share-link-input:focus {
  border-color: var(--blog-text2);
}
.share-copy-btn {
  flex-shrink: 0;
  height: 34px;
  padding: 0 20px;
  border: none;
  border-radius: 6px;
  /* 用文字色作底色、卡片色作文字色：明暗主题下都能得到对比清晰的反色按钮 */
  background: var(--blog-text);
  color: var(--blog-card);
  font-family: inherit;
  font-size: 13px;
  cursor: pointer;
  transition: opacity 0.15s;
}
.share-copy-btn:hover {
  opacity: 0.8;
}

@media (max-width: 640px) {
  .share-body {
    flex-direction: column;
  }
  /* 窄屏下二维码保持原尺寸居中，拉满整行会变成一大块白底 */
  .share-qr {
    align-self: center;
  }
}

@media (max-width: 960px) {
  .article-layout {
    flex-direction: column;
  }
  .article-main {
    width: 100%;
    max-width: 100%;
    overflow-x: hidden;
  }
  .article-sidebar {
    width: 100%;
    position: static;
  }
}
@media (max-width: 600px) {
  .article-card,
  .related-card,
  .comment-card {
    padding: 16px;
  }
  .article-nav {
    flex-direction: column;
  }
  .form-row {
    flex-direction: column;
  }
}
</style>

<style>
/* 分享弹窗在窄屏下收窄：弹窗被 teleport 到 body，scoped 选择器覆盖不到，只能写在全局块里 */
@media (max-width: 700px) {
  .share-dialog {
    --el-dialog-width: 92vw !important;
    width: 92vw !important;
  }
}

/* 代码块容器 */
.article-content .md-editor-code {
  max-width: 100% !important;
  width: 100% !important;
  box-sizing: border-box !important;
}
/* pre 限制宽度 */
.article-content .md-editor-code > pre {
  max-width: 100% !important;
  box-sizing: border-box !important;
}

.article-content .md-editor-code > pre > code {
  max-width: 100% !important;
  box-sizing: border-box !important;
  overflow-x: auto !important;
  display: block !important;
}
/* md-editor-code-block */
.article-content .md-editor-code .md-editor-code-block {
  width: auto !important;
  min-width: 0 !important;
}
/* summary 不浮在导航栏上方 */
.article-content .md-editor-code > .md-editor-code-head {
  z-index: 1 !important;
  position: relative !important;
}
</style>
