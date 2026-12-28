import { defineStore } from 'pinia'
import { ref, computed, watch } from 'vue'

export const useThemeStore = defineStore(
  'theme',
  () => {
    const mode = ref('auto')
    const mql = window.matchMedia('(prefers-color-scheme: dark)')
    const systemDark = ref(mql.matches)

    const isDark = computed(() => {
      if (mode.value === 'dark') return true
      if (mode.value === 'light') return false
      return systemDark.value
    })

    const applyTheme = () => {
      document.documentElement.classList.toggle('dark', isDark.value)
    }

    mql.addEventListener('change', (e) => {
      systemDark.value = e.matches
    })

    const toggle = () => {
      const currentIsDark = isDark.value
      mode.value = currentIsDark ? 'light' : 'dark'
    }

    watch(isDark, applyTheme, { immediate: true })

    return { mode, isDark, toggle, applyTheme }
  },
  {
    persist: {
      pick: ['mode']
    }
  }
)
