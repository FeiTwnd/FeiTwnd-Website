<script setup>
/**
 * 足迹页开屏场景（纯展示）
 *
 * 景物分层入场与小人步态都由 CSS 驱动（样式见 view/Footprint/footprint.css），
 * 退场与「小人化为圆点飞向地图」的衔接由父组件的入场编排控制。
 */
import { ref } from 'vue'

defineEmits(['skip'])
const root = ref(null)
defineExpose({ root })
</script>

<template>
  <div id="splash" ref="root">
    <svg viewBox="0 0 200 240" aria-hidden="true">
      <g class="L L-sun">
        <g class="sun">
          <circle cx="170" cy="36" r="11" class="sun-core" />
          <g class="sun-rays" stroke-width="1.6" stroke-linecap="round">
            <line x1="170" y1="18" x2="170" y2="13" />
            <line x1="170" y1="54" x2="170" y2="59" />
            <line x1="152" y1="36" x2="147" y2="36" />
            <line x1="188" y1="36" x2="193" y2="36" />
            <line x1="157" y1="23" x2="154" y2="20" />
            <line x1="183" y1="49" x2="186" y2="52" />
            <line x1="183" y1="23" x2="186" y2="20" />
            <line x1="157" y1="49" x2="154" y2="52" />
          </g>
        </g>
      </g>
      <g class="L L-bird">
        <g
          class="birds"
          fill="none"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path
            class="bird"
            stroke-width="1.8"
            d="M30 38Q35 31 40 38Q45 31 50 38"
          />
          <path
            class="bird bird-2"
            stroke-width="1.4"
            d="M48 28Q52 23 56 28Q60 23 64 28"
          />
          <path
            class="bird bird-3"
            stroke-width="1.4"
            d="M20 48Q23 43 26 48Q29 43 32 48"
          />
        </g>
      </g>
      <g class="L L-far">
        <g class="mountains-far">
          <path d="M-20 190 20 130 60 190Z" />
          <path d="M40 190 100 110 160 190Z" />
          <path d="M130 190 170 130 210 190Z" />
        </g>
      </g>
      <g class="L L-near">
        <g class="mountains">
          <path d="M-30 180 30 100 90 180Z" />
          <path d="M50 180 120 75 190 180Z" />
          <path d="M150 180 190 110 230 180Z" />
        </g>
      </g>
      <g class="trees">
        <g class="L L-tree" style="--d: 0.55s">
          <g class="tree tree-1">
            <rect x="29" y="162" width="4" height="10" rx="1" />
            <path d="M19 165 31 148 43 165Z" />
            <path d="M21 157 31 142 41 157Z" />
          </g>
        </g>
        <g class="L L-tree" style="--d: 0.7s">
          <g class="tree tree-2">
            <rect x="158" y="148" width="3" height="7" rx="1" />
            <path d="M151 150 160 137 169 150Z" />
            <path d="M153 144 160 133 167 144Z" />
          </g>
        </g>
        <g class="L L-tree" style="--d: 0.62s">
          <g class="tree tree-3">
            <rect x="140" y="160" width="4" height="9" rx="1" />
            <path d="M129 163 142 145 155 163Z" />
            <path d="M131 155 142 139 153 155Z" />
          </g>
        </g>
      </g>
      <g class="L L-cloud">
        <g class="clouds">
          <g class="cloud">
            <ellipse cx="45" cy="55" rx="16" ry="9" />
            <ellipse cx="60" cy="50" rx="12" ry="8" />
            <ellipse cx="30" cy="53" rx="10" ry="7" />
          </g>
          <g class="cloud cloud-2">
            <ellipse cx="160" cy="52" rx="14" ry="8" />
            <ellipse cx="172" cy="48" rx="10" ry="6" />
            <ellipse cx="148" cy="50" rx="9" ry="6" />
          </g>
        </g>
      </g>
      <g class="L L-ground">
        <path
          class="slope"
          d="M-20 220 220 165"
          stroke-width="4"
          stroke-linecap="round"
        />
        <path
          class="trail"
          d="M-5 226 25 213 48 210 68 204 85 196 100 190 118 184 140 178 168 170"
        />
        <g class="steps-layer" />
      </g>
      <g class="L L-hiker">
        <g class="hiker-wrap">
          <g class="hiker">
            <ellipse class="shadow" cx="102" cy="196" rx="26" ry="5" />
            <g class="back-leg">
              <path class="thigh" d="M100 148v24" />
              <g class="shin-group">
                <path class="shin" d="M100 172v19q0 3 3 3h8" />
              </g>
            </g>
            <g class="back-arm">
              <path class="upper-arm" d="M100 103v22" />
              <g class="forearm-group">
                <path class="forearm" d="M100 125 98 141" />
              </g>
            </g>
            <g class="backpack">
              <rect
                class="pack-roll"
                x="77"
                y="95"
                width="26"
                height="9"
                rx="4.5"
              />
              <rect
                class="pack-main"
                x="76"
                y="102"
                width="27"
                height="45"
                rx="9"
              />
              <rect
                class="pack-pocket"
                x="81"
                y="126"
                width="15"
                height="11"
                rx="4"
              />
              <path class="pack-strap" d="M99 105Q89 113 87 128" />
            </g>
            <path
              class="torso"
              d="M95 100Q100 96 105 100L109 150Q100 155 91 150Z"
            />
            <g class="head-group">
              <circle class="head" cx="104" cy="87" r="12" />
              <path
                class="hat"
                d="M90 82Q90 69 104 68 118 69 118 80L127 82Q129 85 123 85L94 86Q88 86 90 82Z"
              />
            </g>
            <g class="front-leg">
              <path class="thigh" d="M100 148v24" />
              <g class="shin-group">
                <path class="shin" d="M100 172v19q0 3 3 3h8" />
              </g>
            </g>
            <g class="front-arm">
              <path class="upper-arm" d="M100 103v22" />
              <g class="forearm-group">
                <path class="forearm" d="M100 125 104 141" />
                <line class="pole" x1="103" y1="132" x2="120" y2="190" />
              </g>
            </g>
          </g>
        </g>
      </g>
    </svg>
    <div class="sp-copy">
      <span class="sp-a">正在打包行囊…</span>
      <span class="sp-b wait">出发</span>
    </div>
    <div class="sp-bar"><i class="sp-fill" /></div>
    <button class="sp-skip" @click="$emit('skip')">跳过</button>
  </div>
</template>
