import { h } from 'vue'

/** 足迹页线性图标（24×24 描边路径） */
const ICONS = {
  replay: 'M4 10a8 8 0 1 1 1 7M4 4v6h6',
  map: 'M3 6l6-2 6 2 6-2v14l-6 2-6-2-6 2zM9 4v14M15 6v14',
  time: 'M12 7v5l3 2M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0',
  moon: 'M20 14.5A8.5 8.5 0 0 1 9.5 4 8.5 8.5 0 1 0 20 14.5Z',
  sun: 'M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5',
  home: 'M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z',
  plus: 'M5 12h14M12 5v14',
  minus: 'M5 12h14',
  go: 'M4 12h16m-6-6 6 6-6 6',
  left: 'M15 6l-6 6 6 6',
  right: 'M9 6l6 6-6 6',
  close: 'M6 6l12 12M6 18 18 6',
  img: 'M3 5h18v14H3zM3 15l5-5 4 4 3-3 6 6M15 9h1'
}

const FpIcon = (props) =>
  h('svg', { class: 'ico', viewBox: '0 0 24 24', 'aria-hidden': 'true' }, [
    h('path', { d: ICONS[props.name] })
  ])
FpIcon.props = ['name']

export default FpIcon
