/**
 * 足迹地图的地理数据与投影
 *
 * 省界与城市边界都是预先抽稀、按千分之一度量化的整数坐标（public/geo 下的静态文件），
 * 运行时投影成平面坐标并构建 Path2D。
 */

const RAD = Math.PI / 180

/* Albers 等积圆锥投影（标准纬线 25°N / 47°N，中央经线 105°E），输出单位放大到千 */
const P1 = 25 * RAD
const P2 = 47 * RAD
const P0 = 36 * RAD
const L0 = 105
const NN = (Math.sin(P1) + Math.sin(P2)) / 2
const CC = Math.cos(P1) ** 2 + 2 * NN * Math.sin(P1)
const RHO0 = Math.sqrt(CC - 2 * NN * Math.sin(P0)) / NN

export const proj = (lon, lat) => {
  const r = Math.sqrt(CC - 2 * NN * Math.sin(lat * RAD)) / NN
  const t = NN * (lon - L0) * RAD
  return [r * Math.sin(t) * 1000, -(RHO0 - r * Math.cos(t)) * 1000]
}

export const PROVINCES = {
  11: '北京',
  12: '天津',
  13: '河北',
  14: '山西',
  15: '内蒙古',
  21: '辽宁',
  22: '吉林',
  23: '黑龙江',
  31: '上海',
  32: '江苏',
  33: '浙江',
  34: '安徽',
  35: '福建',
  36: '江西',
  37: '山东',
  41: '河南',
  42: '湖北',
  43: '湖南',
  44: '广东',
  45: '广西',
  46: '海南',
  50: '重庆',
  51: '四川',
  52: '贵州',
  53: '云南',
  54: '西藏',
  61: '陕西',
  62: '甘肃',
  63: '青海',
  64: '宁夏',
  65: '新疆',
  71: '台湾',
  81: '香港',
  82: '澳门'
}

/* 城市数据里没有地级要素的省级单位：用省界轮廓与固定中心点 */
const PROVINCE_CENTER = {
  11: [116.4, 39.9],
  12: [117.2, 39.08],
  31: [121.47, 31.23],
  50: [106.55, 29.56],
  71: [121.0, 23.7],
  81: [114.17, 22.32],
  82: [113.55, 22.17]
}

let cache = null

const fetchJson = async (name) => {
  const res = await fetch(`${import.meta.env.BASE_URL}geo/${name}`)
  if (!res.ok) throw new Error(`加载 ${name} 失败`)
  return res.json()
}

const ringPoints = (ring) => {
  const pts = []
  for (let i = 0; i < ring.length; i += 2) {
    pts.push(proj(ring[i] / 1000, ring[i + 1] / 1000))
  }
  return pts
}

const addRing = (path, pts) => {
  pts.forEach(([x, y], i) => (i ? path.lineTo(x, y) : path.moveTo(x, y)))
  path.closePath()
}

/** 加载并构建地图底图（结果缓存，重复进入页面不再请求） */
export async function loadGeo() {
  if (cache) return cache
  const [provinces, cities] = await Promise.all([
    fetchJson('china-provinces.json'),
    fetchJson('china-cities.json')
  ])
  const land = new Path2D()
  const box = { x0: Infinity, y0: Infinity, x1: -Infinity, y1: -Infinity }
  for (const group of Object.values(provinces)) {
    for (const ring of group) {
      // 南海诸岛（整环纬度低于 18°）不绘制
      let maxLat = -90
      for (let i = 1; i < ring.length; i += 2)
        maxLat = Math.max(maxLat, ring[i] / 1000)
      if (maxLat < 18) continue
      const pts = ringPoints(ring)
      addRing(land, pts)
      for (const [x, y] of pts) {
        box.x0 = Math.min(box.x0, x)
        box.y0 = Math.min(box.y0, y)
        box.x1 = Math.max(box.x1, x)
        box.y1 = Math.max(box.y1, y)
      }
    }
  }
  cache = { provinces, cities, land, box }
  return cache
}

/**
 * 解析一条足迹：城市边界、坐标中心与所属省份
 * @param {object} geo loadGeo() 的结果
 * @param {string|number} cityCode 行政区划代码
 */
export function resolveCity(geo, cityCode) {
  const code = Number(cityCode)
  const pcode = Math.floor(code / 10000)
  const path = new Path2D()
  const city = geo.cities[code]
  let center
  if (city) {
    city.r.forEach((ring) => addRing(path, ringPoints(ring)))
    center = city.c
  } else {
    ;(geo.provinces[pcode] || []).forEach((ring) =>
      addRing(path, ringPoints(ring))
    )
    center = PROVINCE_CENTER[pcode] || [104, 35]
  }
  return {
    path,
    lon: center[0],
    lat: center[1],
    pos: proj(center[0], center[1]),
    province: PROVINCES[pcode] || ''
  }
}
