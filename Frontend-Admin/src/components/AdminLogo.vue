<script setup>
defineProps({ saveCount: { type: Number, default: 0 } })
</script>

<template>
  <svg
    viewBox="0 0 256 256"
    fill="#FCF8F0"
    aria-hidden="true"
    focusable="false"
  >
    <rect width="256" height="256" rx="46.08" fill="#202123" />
    <path
      d="M44 65L55 62C62 50 76 47 88 54C96 59 98 67 102 76C132 111 150 132 194 141Q171 144 151 142L191 180Q149 161 118 160Q126 175 126 192H105C105 177 98 171 85 160C65 143 58 124 61 96Q64 72 44 65Z"
    />
    <path d="M41 191H217V206H41Z" />
    <path
      :key="saveCount"
      :class="{ blink: saveCount > 0 }"
      d="M202 148H217V191H202Z"
    />
  </svg>
</template>

<style scoped>
@media (prefers-reduced-motion: no-preference) {
  .blink {
    animation: cursor-blink 0.46s ease-in-out 2;
  }
}
@keyframes cursor-blink {
  30%,
  65% {
    opacity: 0;
  }
}
</style>
