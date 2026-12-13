<script setup>
/**
 * 城市图集（/footprint/city/:id，足迹页子路由）
 *
 * 数据由父页面统一加载后注入；进入时封面从卡片 / 时间线缩略图飞到大图位置，返回时飞回。
 * 灯箱支持键盘左右、触摸滑动切换，图片交叉淡入。
 */
import {
  ref,
  computed,
  inject,
  watch,
  nextTick,
  onMounted,
  onUnmounted
} from 'vue'
import { useRoute } from 'vue-router'
import FpIcon from './FpIcon'

const route = useRoute()
const fp = inject('footprint')

const galleryEl = ref(null)
const heroEl = ref(null)
const heroReady = ref(false)
const bodyIn = ref(false)
const lbRef = ref(null)
const frameRef = ref(null)
const lbIndex = ref(0)

const id = computed(() => Number(route.params.id))
const city = computed(
  () => fp.cities.value.find((c) => c.id === id.value) || null
)
const loading = computed(() => !fp.cities.value.length && !fp.loadError.value)

const ratios = ref({})
const onImgLoad = (e, k) => {
  const im = e.target
  im.classList.add('loaded')
  ratios.value = {
    ...ratios.value,
    [k]: (im.naturalWidth / im.naturalHeight || 1.5).toFixed(3)
  }
}

async function enter() {
  const c = city.value
  if (!c) return
  document.title = `${c.short} - 足迹 - FeiTwnd`
  await nextTick()
  heroReady.value = false
  await fp.flyIn(c.id, heroEl.value)
  heroReady.value = true
  requestAnimationFrame(() => (bodyIn.value = true))
}

function back() {
  const scrolled =
    (galleryEl.value?.closest('#gallery')?.scrollTop || 0) >
    (heroEl.value?.offsetHeight || 0)
  closeLb()
  fp.closeGallery(id.value, heroReady.value ? heroEl.value : null, scrolled)
}

/* ---- 灯箱 ---- */
function openLb(k) {
  const imgs = city.value?.images || []
  if (!imgs.length) return
  lbIndex.value = Math.max(0, Math.min(k, imgs.length - 1))
  const fr = frameRef.value
  const old = fr.querySelector('img')
  const im = new Image()
  im.src = imgs[lbIndex.value]
  im.alt = ''
  im.style.opacity = 0
  fr.append(im)
  const show = () => (im.style.opacity = 1)
  im.complete ? requestAnimationFrame(show) : (im.onload = show)
  if (old) {
    old.style.opacity = 0
    setTimeout(() => old.remove(), 420)
  }
  if (!lbRef.value.open) lbRef.value.showModal()
}
function closeLb() {
  if (lbRef.value?.open) lbRef.value.close()
}
const onLbClose = () => frameRef.value && (frameRef.value.innerHTML = '')
const onLbClick = (e) => {
  if (e.target === lbRef.value || e.target === frameRef.value) closeLb()
}
const onLbKey = (e) => {
  if (e.key === 'ArrowLeft') openLb(lbIndex.value - 1)
  if (e.key === 'ArrowRight') openLb(lbIndex.value + 1)
}
let touchX = 0
const onTouchStart = (e) => (touchX = e.touches[0].clientX)
const onTouchEnd = (e) => {
  const d = e.changedTouches[0].clientX - touchX
  if (Math.abs(d) > 50) openLb(lbIndex.value - Math.sign(d))
}

watch(city, (c, old) => c && c !== old && enter())
onMounted(() => {
  galleryEl.value?.closest('#gallery')?.scrollTo(0, 0)
  if (city.value) enter()
})
onUnmounted(() => {
  closeLb()
  document.title = '足迹 - FeiTwnd'
})
</script>

<template>
  <div ref="galleryEl" class="fp-gallery-page">
    <div class="gbar">
      <button class="back" @click="back">
        <FpIcon name="left" /> 返回{{
          fp.view.value === 'map' ? '地图' : '时间线'
        }}
      </button>
      <span v-if="city" class="mono">{{ city.images.length }} PHOTOS</span>
    </div>

    <p v-if="loading" class="desc fp-error">加载中…</p>
    <p v-else-if="!city" class="desc fp-error">
      {{
        fp.loadError.value
          ? '足迹加载失败，请稍后刷新重试'
          : '这座城市不存在或已隐藏'
      }}
    </p>
    <template v-else>
      <div ref="heroEl" class="hero" @click="openLb(0)">
        <img
          v-if="city.images[0]"
          :src="city.images[0]"
          alt=""
          :style="{ opacity: heroReady ? 1 : 0 }"
        />
        <div class="heroText gbody" :class="{ pre: !bodyIn }">
          <div class="mono">
            {{ fp.fmtDate(city.date) }} · {{ city.province }}
          </div>
          <h1>{{ city.short }}</h1>
          <p>{{ city.lat.toFixed(2) }}° N &nbsp;{{ city.lon.toFixed(2) }}° E</p>
        </div>
      </div>
      <div class="photos gbody" :class="{ pre: !bodyIn }">
        <div class="row">
          <h2>沿途拾影</h2>
          <span class="mono">{{
            city.images.length ? '点击查看大图' : '这座城市还没有照片'
          }}</span>
        </div>
        <div class="grid">
          <button
            v-for="(u, k) in city.images"
            :key="u + k"
            :style="{ animationDelay: 200 + k * 60 + 'ms', '--r': ratios[k] }"
            @click="openLb(k)"
          >
            <img
              class="fade"
              loading="lazy"
              :src="u"
              alt=""
              @load="onImgLoad($event, k)"
            />
          </button>
        </div>
      </div>
    </template>

    <dialog
      ref="lbRef"
      @click="onLbClick"
      @keydown="onLbKey"
      @close="onLbClose"
      @touchstart.passive="onTouchStart"
      @touchend="onTouchEnd"
    >
      <div ref="frameRef" class="frame" />
      <button
        id="lbClose"
        class="round"
        title="关闭"
        aria-label="关闭"
        @click="closeLb"
      >
        <FpIcon name="close" />
      </button>
      <button
        id="lbPrev"
        class="round"
        title="上一张"
        aria-label="上一张"
        :disabled="!lbIndex"
        @click="openLb(lbIndex - 1)"
      >
        <FpIcon name="left" />
      </button>
      <button
        id="lbNext"
        class="round"
        title="下一张"
        aria-label="下一张"
        :disabled="!city || lbIndex >= city.images.length - 1"
        @click="openLb(lbIndex + 1)"
      >
        <FpIcon name="right" />
      </button>
      <p id="lbNum" class="mono">
        {{ city?.short }} &nbsp; {{ lbIndex + 1 }} / {{ city?.images.length }}
      </p>
    </dialog>
  </div>
</template>
