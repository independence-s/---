import { ref, shallowRef, watch } from 'vue'
import { api } from './api'
import type { Stall } from './catalog'

export function useStallStatus(getStalls: () => Stall[]) {
  const live = shallowRef(new Map<number, Stall>())
  const unavailable = ref(false)

  watch(getStalls, (stalls, _, onCleanup) => {
    live.value = new Map(stalls.map(stall => [stall.id, stall]))
    unavailable.value = false
    if (!stalls.length) return

    const canteenId = stalls[0].canteenId
    const controller = new AbortController()
    const { signal } = controller
    let refreshing = false

    async function refresh() {
      if (document.hidden || refreshing) return
      refreshing = true
      try {
        const latest = await api<Stall[]>(`/catalog/canteens/${canteenId}/stalls`, { signal })
        if (!signal.aborted) {
          live.value = new Map(latest.map(stall => [stall.id, stall]))
          unavailable.value = false
        }
      } catch {
        if (!signal.aborted) unavailable.value = true
      } finally {
        refreshing = false
      }
    }

    const timer = window.setInterval(refresh, 3_000)
    document.addEventListener('visibilitychange', refresh)
    onCleanup(() => {
      controller.abort()
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', refresh)
    })
  }, { immediate: true })

  return {
    waitingLabel(stallId: number) {
      const count = unavailable.value ? undefined : live.value.get(stallId)?.waitingDiners
      return count == null ? '等餐人数暂不可用' : `${count} 人等餐`
    },
    isAcceptingOrders(stallId: number) {
      return live.value.get(stallId)?.acceptingOrders === true
    },
  }
}
