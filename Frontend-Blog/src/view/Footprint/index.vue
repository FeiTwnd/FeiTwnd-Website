<script setup>
/**
 * 足迹页：平面中国地图 + 时间线 + 城市图集
 *
 * 地图绘制与交互见 mapEngine.js，入场动画见 intro.js，样式见 footprint.css。
 * 图集是子路由（/footprint/city/:id），封面图在卡片 / 时间线与图集大图之间做共享元素过渡。
 */
import {
  ref,
  shallowRef,
  computed,
  onMounted,
  onUnmounted,
  nextTick,
  watch,
  provide
} from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getVisibleFootprints, getCityImages } from '@/api/footprint'
import { useThemeStore, useVisitorStore } from '@/stores'
import FootprintSplash from '@/components/FootprintSplash.vue'
import FpIcon from './FpIcon'
import { loadGeo, resolveCity } from './geo'
import { createMapEngine } from './mapEngine'
import { createIntro } from './intro'
import './footprint.css'

const route = useRoute()
const router = useRouter()
const themeStore = useThemeStore()
const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches

const rootEl = ref(null)
const canvasEl = ref(null)
const coverEl = ref(null)
const splashRef = ref(null)
const navRef = ref(null)
const thumbStyle = ref({})
const pinEls = []

const cities = shallowRef([])
const selected = ref(-1)
const view = ref('map')
const loadError = ref(false)
const splashOn = ref(route.name !== 'cityGallery' && !reduced)
const stats = ref({ city: 0, prov: 0, year: '—' })
const tlKey = ref(0)

const inGallery = computed(() => route.name === 'cityGallery')
const current = computed(() => cities.value[selected.value] || null)
const provinceCount = computed(
  () => new Set(cities.value.map((c) => c.province)).size
)
const yearRange = computed(() => {
  const list = cities.value
  if (!list.length) return ''
  const a = list[0].date.slice(0, 4),
    b = list.at(-1).date.slice(0, 4)
  return a === b ? a : `${a}—${b}`
})
/* 时间线：按年份倒序分组 */
const timeline = computed(() => {
  const groups = []
  for (let i = cities.value.length - 1; i >= 0; i--) {
    const c = cities.value[i],
      y = c.date.slice(0, 4)
    if (!groups.length || groups.at(-1).year !== y)
      groups.push({ year: y, items: [] })
    groups.at(-1).items.push({ ...c, index: i })
  }
  return groups
})

const shortName = (n) => n.replace(/(市|地区|自治州|盟)$/, '')
const fmtDate = (d) => d.replaceAll('-', '.')

let engine = null
let intro = null

/* ---- 数据 ---- */
async function loadData() {
  const [geo, res] = await Promise.all([loadGeo(), getVisibleFootprints()])
  const list = (res.data?.data ?? []).filter((f) => f.visitTime && f.cityCode)
  list.sort((a, b) => a.visitTime.localeCompare(b.visitTime))
  const images = await Promise.allSettled(list.map((f) => getCityImages(f.id)))
  cities.value = list.map((f, i) => {
    const g = resolveCity(geo, f.cityCode)
    const imgs =
      images[i].status === 'fulfilled' ? (images[i].value.data?.data ?? []) : []
    return {
      id: f.id,
      name: f.cityName,
      short: shortName(f.cityName),
      date: f.visitTime,
      province: g.province,
      lon: g.lon,
      lat: g.lat,
      pos: g.pos,
      path: g.path,
      images: imgs.map((x) => String(x.imageUrl || '').trim()).filter(Boolean)
    }
  })
  return geo
}

/* 地图主体占据的屏幕区域：桌面端在右侧，移动端夹在标题与卡片之间 */
function mapArea(W, H) {
  if (W <= 900) {
    const top =
      rootEl.value.querySelector('.intro').getBoundingClientRect().bottom + 12
    const bot =
      rootEl.value.querySelector('#card').getBoundingClientRect().top - 12
    return { x0: W * 0.03, x1: W * 0.97, y0: top, y1: bot }
  }
  return { x0: W * 0.33, x1: W * 0.95, y0: 84, y1: H - 40 }
}

/* ---- 城市卡片：封面叠层渐显，不硬切 ---- */
function setCover(c) {
  const el = coverEl.value
  if (!el) return
  el.querySelectorAll('img.top,.empty').forEach((old) => {
    old.classList.remove('top')
    old.animate([{ opacity: 1 }, { opacity: 0 }], {
      duration: 500,
      delay: 150,
      fill: 'forwards'
    }).onfinish = () => old.remove()
  })
  let next
  if (c.images[0]) {
    next = new Image()
    next.src = c.images[0]
    next.alt = c.name
    next.className = 'top'
    next.style.opacity = 0
    const show = () =>
      next.animate(
        [
          { opacity: 0, transform: 'scale(1.06)' },
          { opacity: 1, transform: 'scale(1)' }
        ],
        {
          duration: 700,
          easing: 'cubic-bezier(.22,.8,.24,1)',
          fill: 'forwards'
        }
      )
    next.complete ? show() : (next.onload = show)
  } else {
    next = document.createElement('div')
    next.className = 'empty'
    next.textContent = c.short
  }
  el.prepend(next)
}

function select(i, focus) {
  const n = cities.value.length
  if (!n || !engine) return
  i = (i + n) % n
  const changed =
    i !== selected.value || !coverEl.value?.querySelector('.top,.empty')
  selected.value = i
  engine.st.selected = i
  pinEls.forEach((p, j) => p?.classList.toggle('sel', j === i))
  if (changed) setCover(cities.value[i])
  if (focus) engine.focusCity(i)
}

/* ---- 视图切换 ---- */
function setView(v) {
  if (view.value === v) return
  view.value = v
  if (v === 'time') {
    tlKey.value++
    nextTick(() => rootEl.value?.querySelector('#timeline')?.scrollTo(0, 0))
  }
  nextTick(moveThumb)
}
function moveThumb() {
  const a = navRef.value?.querySelector('button.active')
  if (a)
    thumbStyle.value = {
      left: a.offsetLeft + 'px',
      width: a.offsetWidth + 'px'
    }
}

/* ---- 图集：共享元素过渡 ---- */
let flight = null
const flyer = (url, rect) => {
  const f = new Image()
  f.src = url
  f.className = 'flyer'
  Object.assign(f.style, {
    left: rect.left + 'px',
    top: rect.top + 'px',
    width: rect.width + 'px',
    height: rect.height + 'px'
  })
  rootEl.value.append(f)
  return f
}
const flyKeyframes = (from, to, r0, r1) => [
  {
    transform: `translate(${from.left - to.left}px,${from.top - to.top}px) scale(${from.width / to.width},${from.height / to.height})`,
    borderRadius: r0
  },
  { transform: 'none', borderRadius: r1 }
]

function openGallery(i, srcEl) {
  const c = cities.value[i]
  if (!c) return
  flight =
    srcEl && c.images[0] && !reduced
      ? { id: c.id, url: c.images[0], rect: srcEl.getBoundingClientRect() }
      : null
  router.push({ name: 'cityGallery', params: { id: c.id } })
}

/** 图集挂载后调用：把封面从来源位置飞到大图位置，返回动画完成的 Promise */
async function flyIn(id, heroEl) {
  const f = flight
  flight = null
  if (!f || f.id !== id || !heroEl) return
  const to = heroEl.getBoundingClientRect()
  const el = flyer(f.url, to)
  await el.animate(
    flyKeyframes(f.rect, to, '9px', getComputedStyle(heroEl).borderRadius),
    {
      duration: 620,
      easing: 'cubic-bezier(.3,.8,.2,1)',
      fill: 'forwards'
    }
  ).finished
  el.remove()
}

/** 图集返回：大图飞回卡片封面（地图视图）或时间线缩略图 */
async function closeGallery(id, heroEl, scrolled) {
  const i = cities.value.findIndex((c) => c.id === id)
  const c = cities.value[i]
  if (c && view.value === 'map' && i !== selected.value) select(i, true)
  const back = window.history.state?.back
  const leave = () =>
    back && back.startsWith('/footprint')
      ? router.back()
      : router.replace({ name: 'footprint' })
  if (!c?.images[0] || !heroEl || reduced || scrolled) return leave()
  const from = heroEl.getBoundingClientRect()
  const el = flyer(c.images[0], from)
  leave()
  await new Promise((r) => setTimeout(r, 40))
  const target =
    view.value === 'map'
      ? coverEl.value
      : rootEl.value.querySelector(`.trip[data-id="${id}"] .thumb`)
  if (!target) return el.remove()
  const to = target.getBoundingClientRect()
  Object.assign(el.style, {
    left: to.left + 'px',
    top: to.top + 'px',
    width: to.width + 'px',
    height: to.height + 'px'
  })
  await el.animate(
    flyKeyframes(from, to, getComputedStyle(heroEl).borderRadius, '9px'),
    {
      duration: 560,
      easing: 'cubic-bezier(.3,.8,.2,1)',
      fill: 'forwards'
    }
  ).finished
  el.animate([{ opacity: 1 }, { opacity: 0 }], {
    duration: 250,
    fill: 'forwards'
  }).onfinish = () => el.remove()
}

provide('footprint', {
  cities,
  view,
  loadError,
  flyIn,
  closeGallery,
  shortName,
  fmtDate
})

/* ---- 顶栏操作 ---- */
function replay() {
  if (!intro || intro.running) return
  setView('map')
  intro.run()
}
const resetView = () => engine?.resetView()
const zoom = (f) => engine?.zoomAt(f)
const onResize = () => {
  engine?.fit()
  moveThumb()
}

onMounted(async () => {
  document.documentElement.classList.add('footprint-page')
  useVisitorStore().record()
  moveThumb()
  let geo
  try {
    geo = await loadData()
  } catch {
    loadError.value = true
    splashOn.value = false
    rootEl.value
      ?.querySelectorAll('.reveal')
      .forEach((el) => el.classList.add('on'))
    return
  }
  await nextTick()
  if (!rootEl.value) return
  engine = createMapEngine({
    canvas: canvasEl.value,
    geo,
    cities: cities.value,
    getPins: () => pinEls,
    getArea: mapArea,
    onFrame: () => intro?.frame()
  })
  engine.setDark(themeStore.isDark, true)
  engine.fit()
  engine.st.cam = engine.visitView()
  engine.st.goal = { ...engine.st.cam }
  engine.start()
  intro = createIntro({
    root: rootEl.value,
    engine,
    cities: cities.value,
    pins: () => pinEls,
    withSplash: splashOn.value,
    async showSplash() {
      splashOn.value = true
      await nextTick()
      return splashRef.value.root
    },
    hideSplash: () => (splashOn.value = false),
    setStats: (s) => (stats.value = s),
    onDone: () => select(cities.value.length - 1, false)
  })
  intro.run()
  window.addEventListener('resize', onResize)
})

watch(
  () => themeStore.isDark,
  (d) => engine?.setDark(d)
)

onUnmounted(() => {
  document.documentElement.classList.remove('footprint-page')
  window.removeEventListener('resize', onResize)
  intro?.destroy()
  engine?.destroy()
})
</script>

<template>
  <div
    ref="rootEl"
    class="fp"
    :class="{
      dark: themeStore.isDark,
      'v-time': view === 'time',
      'v-gallery': inGallery
    }"
  >
    <header id="head" class="reveal down">
      <router-link to="/" class="brand">FeiTwnd<span>足迹</span></router-link>
      <nav ref="navRef">
        <i class="thumb" :style="thumbStyle" />
        <button :class="{ active: view === 'map' }" @click="setView('map')">
          <FpIcon name="map" />地图
        </button>
        <button :class="{ active: view === 'time' }" @click="setView('time')">
          <FpIcon name="time" />时间线
        </button>
      </nav>
      <div class="actions">
        <button
          id="replay"
          class="round"
          title="重播入场动画"
          aria-label="重播入场动画"
          @click="replay"
        >
          <FpIcon name="replay" />
        </button>
        <button
          class="round"
          title="切换明暗"
          aria-label="切换明暗"
          @click="themeStore.toggle()"
        >
          <FpIcon :name="themeStore.isDark ? 'sun' : 'moon'" />
        </button>
        <button
          class="round"
          title="返回博客"
          aria-label="返回博客"
          @click="router.push('/')"
        >
          <FpIcon name="home" />
        </button>
      </div>
    </header>

    <main id="stage">
      <canvas id="map" ref="canvasEl" tabindex="0" aria-label="中国足迹地图" />
      <div id="pins">
        <button
          v-for="(c, i) in cities"
          :key="c.id"
          :ref="(el) => (pinEls[i] = el)"
          class="pin"
          :aria-label="c.name"
          @click="select(i, true)"
        >
          <b /><i /><span>{{ c.short }}</span>
        </button>
      </div>
    </main>

    <section class="side">
      <div class="intro">
        <div class="reveal"><h1>走过的地方</h1></div>
        <div class="reveal">
          <p class="desc">沿途的风景，和那些留在路上的日子。</p>
        </div>
        <div class="reveal stats">
          <b>{{ stats.city }}</b
          >座城市<i class="sep" /><b>{{ stats.prov }}</b
          >个省份<i class="sep y" />
          <span class="yr"
            ><b style="font-size: 20px">{{ stats.year }}</b></span
          >
        </div>
      </div>
      <aside id="card" class="reveal">
        <p v-if="loadError" class="desc fp-error">
          足迹加载失败，请稍后刷新重试
        </p>
        <template v-else>
          <button
            ref="coverEl"
            class="cover"
            aria-label="查看图集"
            @click="openGallery(selected, coverEl)"
          >
            <span v-if="current" class="count"
              ><FpIcon name="img" /><em
                >{{ current.images.length }} 张</em
              ></span
            >
          </button>
          <div class="info">
            <Transition name="fp-swap" mode="out-in">
              <div v-if="current" :key="current.id">
                <div class="row">
                  <h2>
                    {{ current.short }}<small>{{ current.province }}</small>
                  </h2>
                  <div class="steps">
                    <button
                      class="round"
                      title="上一城"
                      aria-label="上一城"
                      @click="select(selected - 1, true)"
                    >
                      <FpIcon name="left" />
                    </button>
                    <button
                      class="round"
                      title="下一城"
                      aria-label="下一城"
                      @click="select(selected + 1, true)"
                    >
                      <FpIcon name="right" />
                    </button>
                  </div>
                </div>
                <span class="date mono">{{ fmtDate(current.date) }}</span>
              </div>
            </Transition>
            <button
              class="primary"
              :disabled="!current"
              @click="openGallery(selected, coverEl)"
            >
              查看图集 <FpIcon name="go" />
            </button>
          </div>
        </template>
      </aside>
    </section>

    <div class="tools reveal">
      <button
        class="pill compass round"
        title="复位"
        aria-label="地图复位"
        @click="resetView"
      >
        <svg viewBox="0 0 40 40" width="30" height="30">
          <circle
            cx="20"
            cy="20"
            r="17"
            fill="none"
            stroke="currentColor"
            stroke-width="1.5"
            stroke-dasharray="1 4.3"
            opacity=".5"
          />
          <path fill="currentColor" d="M20 5 15 21h10z" />
          <path
            fill="none"
            stroke="currentColor"
            stroke-width="1.4"
            d="M20 35 15 21h10z"
          />
        </svg>
      </button>
      <div class="pill">
        <button
          class="round"
          title="放大"
          aria-label="放大"
          @click="zoom(1.35)"
        >
          <FpIcon name="plus" />
        </button>
        <button
          class="round"
          title="缩小"
          aria-label="缩小"
          @click="zoom(1 / 1.35)"
        >
          <FpIcon name="minus" />
        </button>
      </div>
    </div>
    <div class="coords mono reveal">
      <template v-if="current"
        >{{ current.lat.toFixed(2) }}° N &nbsp; {{ current.lon.toFixed(2) }}°
        E</template
      >
    </div>

    <section id="timeline">
      <div :key="tlKey" class="tl">
        <h1>一路走来</h1>
        <p class="desc">
          {{ cities.length }} 座城市 · {{ provinceCount }} 个省份 ·
          {{ yearRange }}
        </p>
        <template v-for="(g, gi) in timeline" :key="g.year">
          <div class="year">
            <b>{{ g.year }}</b
            ><span class="mono">{{ g.items.length }} 座城市</span>
          </div>
          <button
            v-for="(c, k) in g.items"
            :key="c.id"
            class="trip in"
            :data-id="c.id"
            :style="{
              animationDelay: Math.min(gi * 3 + k, 10) * 45 + 120 + 'ms'
            }"
            @click="
              openGallery(c.index, $event.currentTarget.querySelector('.thumb'))
            "
          >
            <span class="mono date-col">{{
              c.date.slice(5).replace('-', '.')
            }}</span>
            <div class="thumb">
              <img
                v-if="c.images[0]"
                class="fade"
                loading="lazy"
                :src="c.images[0]"
                alt=""
                @load="$event.target.classList.add('loaded')"
              />
            </div>
            <div>
              <h2>{{ c.short }}</h2>
              <p>
                {{ c.province }} ·
                {{ c.images.length ? c.images.length + ' 张照片' : '暂无照片' }}
                · {{ fmtDate(c.date) }}
              </p>
            </div>
            <FpIcon name="go" />
          </button>
        </template>
      </div>
    </section>

    <section id="gallery">
      <router-view v-slot="{ Component }">
        <Transition name="fp-gallery">
          <component :is="Component" />
        </Transition>
      </router-view>
    </section>

    <FootprintSplash v-if="splashOn" ref="splashRef" @skip="intro?.skip()" />
  </div>
</template>

<style>
html.footprint-page,
html.footprint-page body {
  background: #fff !important;
  overflow: hidden;
}
html.dark.footprint-page,
html.dark.footprint-page body {
  background: #181818 !important;
}
</style>
