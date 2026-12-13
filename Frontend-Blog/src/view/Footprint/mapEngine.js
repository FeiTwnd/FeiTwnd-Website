/**
 * 足迹地图渲染引擎（Canvas 2D）
 *
 * 负责平面中国地图、已访城市填色、按时间顺序的路线、城市标记定位，
 * 以及带惯性的拖拽 / 滚轮 / 双击 / 键盘交互。机位用临界阻尼弹簧平滑过渡，缩放在对数空间插值。
 */

export const clamp = (v, a, b) => Math.max(a, Math.min(b, v))
export const ease = {
  out: (t) => 1 - (1 - t) ** 3,
  inOut: (t) => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2),
  inOutSine: (t) => -(Math.cos(Math.PI * t) - 1) / 2
}

/* 亮 / 暗两套灰阶，切换主题时按进度插值 */
const PAL = {
  land: ['#f2f3f5', '#222222'],
  border: ['#d6d9de', '#363636'],
  shadow: ['rgba(0,0,0,.07)', 'rgba(0,0,0,.5)'],
  visit: ['#c9ccd1', '#454545'],
  sel: ['#303133', '#d0d0d0'],
  route: ['#303133', '#cfcfcf']
}
const hex = (h) =>
  h.startsWith('#')
    ? [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16)).concat(1)
    : h.match(/[\d.]+/g).map(Number)
const PAL_RGB = Object.fromEntries(
  Object.entries(PAL).map(([k, v]) => [k, v.map(hex)])
)
const mix = (k, t) => {
  const [a, b] = PAL_RGB[k]
  const c = a.map((v, i) => v + (b[i] - v) * t)
  return `rgba(${c[0] | 0},${c[1] | 0},${c[2] | 0},${c[3]})`
}

/**
 * @param {object} opt
 * @param {HTMLCanvasElement} opt.canvas
 * @param {{land:Path2D, box:object}} opt.geo
 * @param {{path:Path2D,pos:number[]}[]} opt.cities 按访问时间升序
 * @param {() => HTMLElement[]} opt.getPins 与 cities 一一对应的标记元素
 * @param {() => {x0:number,y0:number,x1:number,y1:number}} opt.getArea 地图主体应占据的屏幕区域
 * @param {() => void} opt.onFrame 每帧绘制后回调
 */
export function createMapEngine(opt) {
  const { canvas, geo, cities } = opt
  const ctx = canvas.getContext('2d')
  const { land, box } = geo
  const pos = cities.map((c) => c.pos)

  let W = 0,
    H = 0,
    DPR = 1,
    base = 1,
    cx = 0,
    cy = 0,
    areaW = 1,
    areaH = 1
  const home = { x: (box.x0 + box.x1) / 2, y: (box.y0 + box.y1) / 2, z: 1 }
  const st = {
    cam: { ...home },
    goal: { ...home },
    vel: { x: 0, y: 0, z: 0 },
    smooth: 0.42,
    selected: cities.length - 1,
    routeProg: Math.max(0, cities.length - 1),
    fillA: cities.map(() => 1),
    interactive: true,
    dark: false,
    labelsDense: false
  }
  let themeT = 0,
    dashOff = 0,
    dragging = false,
    raf = 0,
    last = 0

  /* 时间顺序路线：相邻城市之间画一段向外鼓的二次曲线 */
  const segs = []
  for (let i = 0; i < pos.length - 1; i++) {
    const [x0, y0] = pos[i],
      [x1, y1] = pos[i + 1]
    const dx = x1 - x0,
      dy = y1 - y0
    segs.push({
      x0,
      y0,
      x1,
      y1,
      cx: (x0 + x1) / 2 - dy * 0.22,
      cy: (y0 + y1) / 2 + dx * 0.22,
      len: Math.hypot(dx, dy) || 1
    })
  }
  const bez = (s, t) => {
    const u = 1 - t
    return [
      u * u * s.x0 + 2 * u * t * s.cx + t * t * s.x1,
      u * u * s.y0 + 2 * u * t * s.cy + t * t * s.y1
    ]
  }
  const routePoint = (prog) =>
    prog >= segs.length || !segs.length
      ? pos[pos.length - 1]
      : bez(segs[Math.floor(prog)], prog % 1)
  const routePath = (prog) => {
    const p = new Path2D()
    if (!segs.length) return p
    p.moveTo(segs[0].x0, segs[0].y0)
    const full = Math.floor(prog)
    for (let i = 0; i < Math.min(full, segs.length); i++)
      p.quadraticCurveTo(segs[i].cx, segs[i].cy, segs[i].x1, segs[i].y1)
    const f = prog - full,
      s = segs[full]
    if (s && f > 0) {
      const [ex, ey] = bez(s, f)
      p.quadraticCurveTo(
        s.x0 + (s.cx - s.x0) * f,
        s.y0 + (s.cy - s.y0) * f,
        ex,
        ey
      )
    }
    return p
  }

  const toScreen = (x, y, c = st.cam) => [
    cx + (x - c.x) * base * c.z,
    cy + (y - c.y) * base * c.z
  ]
  const toWorld = (sx, sy, c = st.cam) => [
    c.x + (sx - cx) / (base * c.z),
    c.y + (sy - cy) / (base * c.z)
  ]

  function fit() {
    const r = canvas.getBoundingClientRect()
    W = r.width
    H = r.height
    DPR = Math.min(window.devicePixelRatio || 1, 2)
    canvas.width = Math.round(W * DPR)
    canvas.height = Math.round(H * DPR)
    const a = opt.getArea(W, H)
    const bw = box.x1 - box.x0,
      bh = box.y1 - box.y0
    areaW = a.x1 - a.x0
    areaH = a.y1 - a.y0
    base = Math.min(areaW / bw, areaH / bh) * (W <= 900 ? 1.02 : 0.94)
    cx = (a.x0 + a.x1) / 2
    cy = (a.y0 + a.y1) / 2
  }

  function bound(g) {
    g.z = clamp(g.z, 0.85, 4.5)
    const m = (g.z - 1) * 0.5,
      k = 0.2 - m * 0.2
    g.x = clamp(
      g.x,
      box.x0 + (box.x1 - box.x0) * k,
      box.x1 - (box.x1 - box.x0) * k
    )
    g.y = clamp(
      g.y,
      box.y0 + (box.y1 - box.y0) * k,
      box.y1 - (box.y1 - box.y0) * k
    )
    return g
  }

  /* 包含全部去过城市的机位：在地图区域内留少量边距（右侧多留一点给城市名），不小于全国视图 */
  function visitView() {
    if (!pos.length) return { ...home }
    let x0 = Infinity,
      y0 = Infinity,
      x1 = -Infinity,
      y1 = -Infinity
    pos.forEach(([x, y]) => {
      x0 = Math.min(x0, x)
      x1 = Math.max(x1, x)
      y0 = Math.min(y0, y)
      y1 = Math.max(y1, y)
    })
    const bw = Math.max(x1 - x0, (box.x1 - box.x0) * 0.22)
    const bh = Math.max(y1 - y0, (box.y1 - box.y0) * 0.22)
    const z = clamp(
      Math.min(areaW / (bw * 1.16 * base), areaH / (bh * 1.14 * base)),
      1,
      3.2
    )
    return bound({ x: (x0 + x1) / 2 + bw * 0.03, y: (y0 + y1) / 2, z })
  }

  function damp(cur, target, key, smooth, dt) {
    const o = 2 / smooth,
      x = o * dt
    const e = 1 / (1 + x + 0.48 * x * x + 0.235 * x * x * x)
    const ch = cur - target,
      t = (st.vel[key] + o * ch) * dt
    st.vel[key] = (st.vel[key] - o * t) * e
    return target + (ch + t) * e
  }

  function draw() {
    const s = base * st.cam.z,
      t = themeT
    ctx.setTransform(DPR, 0, 0, DPR, 0, 0)
    ctx.clearRect(0, 0, W, H)
    ctx.setTransform(
      DPR * s,
      0,
      0,
      DPR * s,
      DPR * (cx - st.cam.x * s),
      DPR * (cy - st.cam.y * s)
    )
    ctx.lineJoin = 'round'
    // 纸片投影：轻微抬起感，不引入任何彩色
    ctx.save()
    ctx.shadowColor = mix('shadow', t)
    ctx.shadowBlur = 26 * DPR
    ctx.shadowOffsetY = 10 * DPR
    ctx.fillStyle = mix('land', t)
    ctx.fill(land)
    ctx.restore()
    cities.forEach((c, i) => {
      if (st.fillA[i] <= 0) return
      ctx.globalAlpha = st.fillA[i]
      ctx.fillStyle = mix(i === st.selected ? 'sel' : 'visit', t)
      ctx.fill(c.path)
    })
    ctx.globalAlpha = 1
    ctx.strokeStyle = mix('border', t)
    ctx.lineWidth = 0.8 / s
    ctx.stroke(land)
    // 路线：与开屏小径同款的行进虚线
    if (st.routeProg > 0) {
      ctx.strokeStyle = mix('route', t)
      ctx.globalAlpha = st.interactive ? 0.38 : 0.75
      ctx.lineWidth = 1.2 / s
      ctx.lineCap = 'round'
      ctx.setLineDash([3 / s, 4 / s])
      ctx.lineDashOffset = -dashOff / s
      ctx.stroke(routePath(st.routeProg))
      ctx.setLineDash([])
      ctx.globalAlpha = 1
    }
    placePins()
  }

  function placePins() {
    const pins = opt.getPins()
    if (!pins.length) return
    const mobile = W <= 900
    const dots = pos.map((p) => toScreen(...p))
    const taken = []
    const order = [st.selected, ...[...pins.keys()].reverse()].filter(
      (v, i, a) => v >= 0 && a.indexOf(v) === i
    )
    for (const i of order) {
      const p = pins[i]
      if (!p) continue
      const [x, y] = dots[i]
      p.style.transform = `translate3d(${x.toFixed(1)}px,${y.toFixed(1)}px,0)`
      const side = x > W - 90 ? 'w' : 'e'
      if (p.dataset.side !== side) p.dataset.side = side
      const lx = side === 'e' ? x + 12 : x - 60
      const crowded =
        taken.some(([a, b]) => Math.abs(a - lx) < 46 && Math.abs(b - y) < 18) ||
        dots.some(
          ([a, b], j) =>
            j !== i && a > lx - 4 && a < lx + 42 && Math.abs(b - y) < 9
        )
      const show =
        i === st.selected || (!crowded && (!mobile || st.cam.z > 1.6))
      p.classList.toggle('label', show)
      if (show) taken.push([lx, y])
    }
  }

  function loop(now) {
    const dt = clamp((now - last) / 1000, 0, 0.05)
    last = now
    dashOff = (dashOff + dt * 7) % 14
    const target = st.dark ? 1 : 0
    if (themeT !== target)
      themeT = clamp(themeT + (st.dark ? dt : -dt) * 2.5, 0, 1)
    if (!dragging) {
      const { cam, goal } = st
      cam.x = damp(cam.x, goal.x, 'x', st.smooth, dt)
      cam.y = damp(cam.y, goal.y, 'y', st.smooth, dt)
      cam.z = Math.exp(
        damp(Math.log(cam.z), Math.log(goal.z), 'z', st.smooth, dt)
      )
    }
    draw()
    opt.onFrame?.()
    raf = requestAnimationFrame(loop)
  }

  function zoomAt(f, sx = cx, sy = cy) {
    const { goal } = st
    const [wx, wy] = toWorld(sx, sy, goal)
    goal.z = clamp(goal.z * f, 0.85, 4.5)
    goal.x = wx - (sx - cx) / (base * goal.z)
    goal.y = wy - (sy - cy) / (base * goal.z)
    bound(goal)
    st.smooth = 0.32
  }
  function resetView() {
    st.goal = visitView()
    st.smooth = 0.5
  }
  function focusCity(i) {
    const [x, y] = pos[i]
    const g = st.goal
    if (g.z > 1.3) {
      g.x = x
      g.y = y
    } else {
      g.x = home.x + (x - home.x) * 0.25
      g.y = home.y + (y - home.y) * 0.25
    }
    bound(g)
    st.smooth = 0.5
  }

  /* ---- 交互 ---- */
  const pts = new Map()
  let lastP = null,
    v = [0, 0],
    t0 = 0,
    moved = 0
  const centroid = () => {
    const a = [...pts.values()]
    const x = a.reduce((s, p) => s + p[0], 0) / a.length
    const y = a.reduce((s, p) => s + p[1], 0) / a.length
    return [
      x,
      y,
      a.length > 1 ? Math.hypot(a[0][0] - a[1][0], a[0][1] - a[1][1]) : 0
    ]
  }
  const local = (e) => {
    const r = canvas.getBoundingClientRect()
    return [e.clientX - r.left, e.clientY - r.top]
  }
  const onDown = (e) => {
    if (!st.interactive || (e.pointerType === 'mouse' && e.button !== 0)) return
    canvas.setPointerCapture(e.pointerId)
    pts.set(e.pointerId, local(e))
    lastP = centroid()
    dragging = true
    v = [0, 0]
    moved = 0
    t0 = performance.now()
    st.goal = { ...st.cam }
    st.vel = { x: 0, y: 0, z: 0 }
    canvas.classList.add('grabbing')
  }
  const onMove = (e) => {
    if (!pts.has(e.pointerId)) return
    pts.set(e.pointerId, local(e))
    const p = centroid(),
      now = performance.now(),
      cam = st.cam
    if (p[2] && lastP[2]) {
      const [wx, wy] = toWorld(p[0], p[1])
      cam.z = clamp(cam.z * (p[2] / lastP[2]), 0.85, 4.5)
      const [nx, ny] = toWorld(p[0], p[1])
      cam.x += wx - nx
      cam.y += wy - ny
    }
    const dx = p[0] - lastP[0],
      dy = p[1] - lastP[1]
    moved += Math.abs(dx) + Math.abs(dy)
    cam.x -= dx / (base * cam.z)
    cam.y -= dy / (base * cam.z)
    bound(cam)
    const k = 1 / Math.max(now - t0, 8)
    v = [
      v[0] * 0.6 - (dx * k * 0.4) / (base * cam.z),
      v[1] * 0.6 - (dy * k * 0.4) / (base * cam.z)
    ]
    t0 = now
    lastP = p
  }
  const onUp = (e) => {
    if (!pts.has(e.pointerId)) return
    pts.delete(e.pointerId)
    if (pts.size) {
      lastP = centroid()
      return
    }
    dragging = false
    canvas.classList.remove('grabbing')
    st.goal = { ...st.cam }
    if (moved > 6 && performance.now() - t0 < 80) {
      st.goal.x += v[0] * 260
      st.goal.y += v[1] * 260
      bound(st.goal)
    }
    st.smooth = 0.42
  }
  const onWheel = (e) => {
    e.preventDefault()
    if (!st.interactive) return
    const [x, y] = local(e)
    zoomAt(Math.exp(clamp(-e.deltaY * 0.0018, -0.3, 0.3)), x, y)
  }
  const onDbl = (e) => {
    if (!st.interactive) return
    const [x, y] = local(e)
    zoomAt(1.6, x, y)
  }
  const onKey = (e) => {
    if (!st.interactive) return
    const g = st.goal,
      step = 40 / (base * g.z),
      k = e.key
    if (k === 'ArrowLeft') g.x -= step
    else if (k === 'ArrowRight') g.x += step
    else if (k === 'ArrowUp') g.y -= step
    else if (k === 'ArrowDown') g.y += step
    else if (k === '+' || k === '=') return zoomAt(1.3)
    else if (k === '-') return zoomAt(1 / 1.3)
    else if (k === 'Home') return resetView()
    else return
    e.preventDefault()
    bound(g)
  }
  canvas.addEventListener('pointerdown', onDown)
  canvas.addEventListener('pointermove', onMove)
  canvas.addEventListener('pointerup', onUp)
  canvas.addEventListener('pointercancel', onUp)
  canvas.addEventListener('wheel', onWheel, { passive: false })
  canvas.addEventListener('dblclick', onDbl)
  canvas.addEventListener('keydown', onKey)

  return {
    st,
    canvas,
    segs,
    home,
    fit,
    bound,
    toScreen,
    routePoint,
    visitView,
    zoomAt,
    resetView,
    focusCity,
    setDark(d, immediate) {
      st.dark = d
      if (immediate) themeT = d ? 1 : 0
    },
    start() {
      cancelAnimationFrame(raf)
      last = performance.now()
      raf = requestAnimationFrame(loop)
    },
    destroy() {
      cancelAnimationFrame(raf)
      canvas.removeEventListener('pointerdown', onDown)
      canvas.removeEventListener('pointermove', onMove)
      canvas.removeEventListener('pointerup', onUp)
      canvas.removeEventListener('pointercancel', onUp)
      canvas.removeEventListener('wheel', onWheel)
      canvas.removeEventListener('dblclick', onDbl)
      canvas.removeEventListener('keydown', onKey)
    }
  }
}
