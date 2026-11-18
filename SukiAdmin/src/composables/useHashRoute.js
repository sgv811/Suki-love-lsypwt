import { computed, onMounted, onUnmounted, ref } from 'vue'
import { routes } from '../router/routes'

export function useHashRoute() {
  const current = ref('home')
  const page = computed(() => routes[current.value])
  function syncRoute() {
    const id = location.hash.slice(1)
    current.value = routes[id] ? id : 'home'
  }
  onMounted(() => { syncRoute(); addEventListener('hashchange', syncRoute) })
  onUnmounted(() => removeEventListener('hashchange', syncRoute))
  return { current, page }
}
