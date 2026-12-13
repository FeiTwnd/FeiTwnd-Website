/**
 * 足迹页入场编排
 *
 * 开屏小人 → 缩成圆点 → 沿弧线飞向第一座城市（地图从落点圆形晕开）
 * → 机位跟随圆点按时间顺序走完全部城市，并逐渐过渡到「包含全部足迹」的机位。
 * 任意阶段跳过都会直接收束到最终状态，界面元素以渐变方式出现，不会硬切。
 */
import { clamp, ease } from './mapEngine'

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const animateFn = (dur, e, fn) =>
  new Promise((r) => {
    const t0 = performance.now()
    ;(function f() {
      const u = clamp((performance.now() - t0) / dur, 0, 1)
      fn(e(u))
      u < 1 ? requestAnimationFrame(f) : r()
    })()
  })

/**
 * @param {object} api
 * @param {HTMLElement} api.root 页面根节点（动态元素挂在这里以继承主题变量）
 * @param {ReturnType<import('./mapEngine').createMapEngine>} api.engine
 * @param {{date:string,province:string,images:string[]}[]} api.cities 按访问时间升序
 * @param {() => HTMLElement[]} api.pins
 * @param {() => Promise<HTMLElement>} api.showSplash 挂载开屏并返回其根节点
 * @param {() => void} api.hideSplash
 * @param {(s:{city:number,prov:number,year:string}) => void} api.setStats
 * @param {() => void} api.onDone 结束后选中最新城市等收尾
 * @param {boolean} api.withSplash false 时（如直接打开图集链接）跳过全部动画
 */
export function createIntro(api) {
  const { root, engine, cities } = api
  const st = engine.st
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const provinces = new Set(cities.map((c) => c.province)).size
  const years = [cities[0]?.date.slice(0, 4), cities.at(-1)?.date.slice(0, 4)]
  const seenProv = new Set()
  const t = { dot: null, tag: null, sp: null, stopSteps: null, tick: null }
  let running = false
  let skipFn = () => {}

  const reveals = () => [...root.querySelectorAll('.reveal')]

  function arrive(i) {
    const p = api.pins()[i]
    if (p) {
      p.classList.remove('pre')
      p.classList.add('pop')
      setTimeout(() => p.classList.remove('pop'), 900)
    }
    const t0 = performance.now()
    ;(function f() {
      const u = clamp((performance.now() - t0) / 500, 0, 1)
      st.fillA[i] = ease.out(u)
      if (u < 1) requestAnimationFrame(f)
    })()
    if (i === 0) seenProv.clear()
    seenProv.add(cities[i].province)
    api.setStats({
      city: i + 1,
      prov: seenProv.size,
      year: cities[i].date.slice(0, 4)
    })
  }

  function setTag(i) {
    if (t.tag)
      t.tag.innerHTML = `<span><em>${cities[i].date.slice(0, 7).replace('-', '.')}</em></span>`
  }

  /* 开屏小人身后留下的脚印：沿坡面后移并渐隐 */
  function footsteps(sp) {
    const layer = sp.querySelector('.steps-layer')
    const NS = 'http://www.w3.org/2000/svg'
    const t0 = performance.now()
    let n = 0
    const id = setInterval(() => {
      const drift = Math.min(1, (performance.now() - t0) / 3200)
      const x = 104 + 16 * (1 - (1 - drift) ** 2) + (n % 2 ? -4 : 3)
      const y = 220 - ((x + 20) * 55) / 240 + 1
      const g = document.createElementNS(NS, 'g')
      const e = document.createElementNS(NS, 'ellipse')
      g.setAttribute('transform', `translate(${x} ${y}) rotate(-13)`)
      e.setAttribute('class', 'step')
      e.setAttribute('rx', '2.6')
      e.setAttribute('ry', '1.1')
      g.append(e)
      layer.append(g)
      e.animate(
        [
          { opacity: 0.55, transform: 'translate(0,0)' },
          { opacity: 0, transform: 'translate(-33px,0)' }
        ],
        { duration: 3400, easing: 'linear', fill: 'forwards' }
      ).onfinish = () => g.remove()
      n++
    }, 600)
    return () => clearInterval(id)
  }

  function finish() {
    t.stopSteps?.()
    removeEventListener('keydown', onKey)
    if (t.sp) {
      const sp = t.sp
      sp.animate([{ opacity: 1 }, { opacity: 0 }], {
        duration: 450,
        fill: 'forwards'
      }).onfinish = () => api.hideSplash()
    }
    engine.canvas.style.clipPath = ''
    st.routeProg = engine.segs.length
    api.pins().forEach((p, i) => p.classList.contains('pre') && arrive(i))
    api.setStats({
      city: cities.length,
      prov: provinces,
      year:
        years[0] && years[0] !== years[1]
          ? `${years[0]}—${years[1]}`
          : years[0] || '—'
    })
    // 圆点并入最新城市的标记后再淡出，标签同步淡出
    const { dot, tag } = t
    t.tick = null
    if (tag)
      tag.animate([{ opacity: 1 }, { opacity: 0 }], {
        duration: 400,
        fill: 'forwards'
      }).onfinish = () => tag.remove()
    if (dot) {
      const [x, y] = engine.toScreen(...cities.at(-1).pos)
      dot.animate(
        [
          { transform: dot.style.transform },
          { transform: `translate(${x}px,${y}px) scale(1.8)`, opacity: 0 }
        ],
        {
          duration: 600,
          easing: 'cubic-bezier(.22,.8,.24,1)',
          fill: 'forwards'
        }
      ).onfinish = () => dot.remove()
    }
    Object.assign(t, { dot: null, tag: null, sp: null, stopSteps: null })
    st.goal = engine.visitView()
    st.smooth = 0.9
    st.interactive = true
    running = false
    api.onDone()
    reveals().forEach((el, k) =>
      setTimeout(() => el.classList.add('on'), k * 90)
    )
  }

  const onKey = (e) => {
    if (e.key === 'Escape' || e.key === ' ' || e.key === 'Enter') skipFn()
  }

  async function run() {
    if (running) return
    if (!cities.length || reduced || !api.withSplash) {
      st.fillA.fill(1)
      st.goal = engine.visitView()
      st.cam = { ...st.goal }
      running = true
      finish()
      return
    }
    running = true
    let skipped = false
    const skipP = new Promise(
      (r) =>
        (skipFn = () => {
          skipped = true
          r()
        })
    )
    const race = (p) => Promise.race([p, skipP])

    reveals().forEach((el) => el.classList.remove('on'))
    api.pins().forEach((p) => {
      p.classList.add('pre')
      p.classList.remove('sel')
    })
    st.fillA.fill(0)
    st.routeProg = 0
    st.selected = -1
    st.interactive = false
    api.setStats({ city: 0, prov: 0, year: '—' })
    // 首城特写机位，地图此时被开屏遮住
    const [fx, fy] = cities[0].pos
    st.cam = { x: fx, y: fy, z: 2.4 }
    st.goal = { ...st.cam }
    st.vel = { x: 0, y: 0, z: 0 }
    const canvas = engine.canvas
    canvas.style.clipPath = 'circle(0px at 50% 50%)'

    const sp = (t.sp = await api.showSplash())
    addEventListener('keydown', onKey)
    t.stopSteps = footsteps(sp)

    // 1) 真实加载进度：封面图预加载（带上限），至少停留 2.6 秒
    const urls = [
      ...new Set(
        cities
          .slice(-8)
          .map((c) => c.images[0])
          .filter(Boolean)
      )
    ]
    let done = 0
    const bar = sp.querySelector('.sp-fill')
    const tick = () =>
      (bar.style.transform = `scaleX(${(done + 1) / (urls.length + 1)})`)
    tick()
    const loads = Promise.all(
      urls.map(
        (u) =>
          new Promise((r) => {
            const im = new Image()
            im.onload = im.onerror = () => {
              done++
              tick()
              r()
            }
            im.src = u
          })
      )
    )
    await race(Promise.all([Promise.race([loads, sleep(4000)]), sleep(2600)]))
    bar.style.transform = 'scaleX(1)'
    if (!skipped) {
      sp.querySelector('.sp-a').classList.add('gone')
      sp.querySelector('.sp-b').classList.remove('wait')
      await race(sleep(650))
    }
    if (skipped) return finish()

    // 2) 小人缩成脚下的圆点，景物分层退场
    const shadow = sp.querySelector('.shadow').getBoundingClientRect()
    const start = [shadow.x + shadow.width / 2, shadow.y + shadow.height / 2]
    const land0 = engine.toScreen(fx, fy, { x: fx, y: fy, z: 2.4 })
    const layers = [
      ...sp.querySelectorAll('.L:not(.L-hiker)'),
      sp.querySelector('.sp-copy'),
      sp.querySelector('.sp-bar'),
      sp.querySelector('.sp-skip')
    ]
    layers.forEach((el, k) =>
      el.animate(
        [
          { opacity: 1, filter: 'blur(0)', transform: 'translateY(0)' },
          { opacity: 0, filter: 'blur(6px)', transform: 'translateY(14px)' }
        ],
        {
          duration: 700,
          delay: k * 35,
          easing: 'cubic-bezier(.5,0,.75,0)',
          fill: 'forwards'
        }
      )
    )
    const hk = sp.querySelector('.L-hiker')
    hk.style.transformOrigin = '55% 96%'
    hk.animate(
      [
        { opacity: 1, transform: 'scale(1)' },
        { opacity: 0, transform: 'scale(.15)' }
      ],
      { duration: 520, easing: 'cubic-bezier(.6,0,.8,.3)', fill: 'forwards' }
    )
    t.stopSteps()
    const dot = (t.dot = document.createElement('div'))
    dot.className = 'fp-traveler'
    root.append(dot)
    const at = (x, y, s) => `translate(${x}px,${y}px) scale(${s})`
    dot.style.transform = at(start[0], start[1], 1)
    await race(
      dot.animate(
        [
          { transform: at(...start, 0) },
          { transform: at(...start, 1.25) },
          { transform: at(...start, 1) }
        ],
        { duration: 520, delay: 260, easing: 'ease-out' }
      ).finished
    )
    if (skipped) return finish()

    // 3) 圆点沿弧线飞向第一座城市，同时开屏底色淡出、地图从落点处圆形晕开
    const W = innerWidth,
      H = innerHeight
    sp.animate(
      [
        { backgroundColor: getComputedStyle(sp).backgroundColor },
        { backgroundColor: 'transparent' }
      ],
      { duration: 900, delay: 350, fill: 'forwards' }
    )
    const mid = [
      (start[0] + land0[0]) / 2,
      Math.min(start[1], land0[1]) -
        Math.max(80, Math.abs(start[0] - land0[0]) * 0.3)
    ]
    const flight = animateFn(1150, ease.inOut, (u) => {
      if (skipped) return
      const land = engine.toScreen(fx, fy)
      const a = (1 - u) * (1 - u),
        b = 2 * (1 - u) * u,
        c = u * u
      dot.style.transform = at(
        a * start[0] + b * mid[0] + c * land[0],
        a * start[1] + b * mid[1] + c * land[1],
        1 - 0.25 * Math.sin(Math.PI * u)
      )
    })
    const R = Math.hypot(W, H) * 1.1
    setTimeout(() => {
      if (skipped) return
      animateFn(1500, ease.out, (u) => {
        if (!skipped)
          canvas.style.clipPath = `circle(${u * R}px at ${land0[0]}px ${land0[1]}px)`
      }).then(() => (canvas.style.clipPath = ''))
    }, 700)
    st.goal.z = 1.9
    st.smooth = 1.1
    await race(flight)
    if (skipped) return finish()
    t.sp = null
    api.hideSplash()

    // 4) 落地成为第一枚标记，然后按时间顺序走完全部城市；机位跟随圆点并逐渐过渡到最终机位
    arrive(0)
    root.querySelector('header.reveal')?.classList.add('on')
    ;[...root.querySelectorAll('.intro .reveal')].forEach((el, k) =>
      setTimeout(() => el.classList.add('on'), 250 + k * 140)
    )
    const tag = (t.tag = document.createElement('div'))
    tag.className = 'fp-tag'
    root.append(tag)
    setTag(0)
    t.tick = () => {
      const [x, y] = engine.toScreen(...engine.routePoint(st.routeProg))
      dot.style.transform = `translate(${x}px,${y}px)`
      tag.style.transform = `translate(${x - 26}px,${y - 30}px)`
    }
    const fin = engine.visitView(),
      z0 = st.cam.z
    st.smooth = 0.6
    // 每段时长按距离开方分配，整体再套一层缓入缓出
    const segs = engine.segs
    const wts = segs.map((s) => Math.sqrt(s.len) + 3)
    const sum = wts.reduce((a, b) => a + b, 0) || 1
    const cum = [0]
    wts.forEach((w) => cum.push(cum.at(-1) + w / sum))
    let reached = 0
    await race(
      animateFn(
        Math.min(4200, 900 + segs.length * 190),
        ease.inOutSine,
        (u) => {
          if (skipped) return
          let k = 0
          while (k < segs.length - 1 && cum[k + 1] < u) k++
          st.routeProg = segs.length
            ? k + clamp((u - cum[k]) / (cum[k + 1] - cum[k] || 1), 0, 1)
            : 0
          while (
            reached < Math.floor(st.routeProg + 1e-6) &&
            reached < cities.length - 1
          ) {
            reached++
            arrive(reached)
            setTag(reached)
          }
          const [px, py] = engine.routePoint(st.routeProg)
          const w = ease.inOut(clamp(u * 1.1 - 0.05, 0, 1))
          st.goal.x = px + (fin.x - px) * w
          st.goal.y = py + (fin.y - py) * w
          st.goal.z = Math.exp(
            Math.log(z0) + (Math.log(fin.z) - Math.log(z0)) * w
          )
        }
      )
    )
    return finish()
  }

  return {
    run,
    skip: () => skipFn(),
    get running() {
      return running
    },
    /** 每帧由引擎回调，驱动圆点与年份标签跟随路线 */
    frame: () => t.tick?.(),
    destroy() {
      skipFn()
      removeEventListener('keydown', onKey)
      t.stopSteps?.()
      t.dot?.remove()
      t.tag?.remove()
    }
  }
}
