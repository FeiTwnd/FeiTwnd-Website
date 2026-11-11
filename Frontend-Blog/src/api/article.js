import request, { baseURL } from '@/utils/request'

/** 获取已发布文章列表（分页） */
export const getArticlePage = (page = 1, pageSize = 10) =>
  request.get('/blog/article/page', { params: { page, pageSize } })

/** 根据 slug 获取文章详情 */
export const getArticleBySlug = (slug) =>
  request.get(`/blog/article/detail/${slug}`)

/** 根据分类ID获取文章列表（分页） */
export const getArticlesByCategory = (categoryId, page = 1, pageSize = 10) =>
  request.get(`/blog/article/category/${categoryId}`, {
    params: { page, pageSize }
  })

/** 获取文章归档（按年月分组） */
export const getArticleArchive = () => request.get('/blog/article/archive')

/** 文章搜索 */
export const searchArticles = (keyword, page = 1, pageSize = 10) =>
  request.get('/blog/article/search', { params: { keyword, page, pageSize } })

/**
 * 文章分享二维码图片地址
 * 图片由浏览器按 img 的缓存策略加载，无需经 axios 取字节再转 URL，因此这里只拼地址
 * @param {string} slug 文章别名
 * @returns {string} 同源二维码图片地址
 */
export const getArticleQrCodeUrl = (slug) =>
  `${baseURL}/blog/article/${encodeURIComponent(slug)}/qrcode`
