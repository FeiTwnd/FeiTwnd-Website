<script setup>
defineProps({ flying: Boolean })
</script>

<template>
  <svg
    viewBox="32 38 192 180"
    fill="currentColor"
    aria-hidden="true"
    focusable="false"
  >
    <path
      fill="#D77B4D"
      d="M172 99L188 96Q193 80 215 78Q211 98 191 100Q211 101 215 121Q195 120 187 102L172 104Z"
    />
    <path
      :class="{ wing: flying }"
      d="M111 109C95 82 73 64 42 50C79 50 119 63 128 82Q130 87 130 92L130 110L110 117Z"
    />
    <path
      d="M130 92Q133 94 137 91C149 82 163 85 170 97L181 100C168 105 167 117 157 130C146 144 129 145 109 160Q82 180 56 206L85 166Q63 172 40 184C68 161 94 154 103 137C80 133 56 118 39 104Q86 117 111 109Z"
    />
  </svg>
</template>

<style scoped>
@media (prefers-reduced-motion: no-preference) {
  .wing {
    transform-origin: 127px 103px;
    animation: wing-beat 0.46s ease-in-out 4;
  }
}
@keyframes wing-beat {
  45% {
    transform: scaleY(0.35) rotate(-8deg);
  }
}
</style>
