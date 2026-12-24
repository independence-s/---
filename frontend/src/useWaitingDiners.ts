import { shallowRef, watch } from 'vue'
import { api } from './api'
import type { Stall } from './catalog'

export function useWaitingDiners(getStalls: () => Stall[]) {
  const counts = shallowRef(new Map<number, number>())

  watch(getStalls, (stalls, _, onCleanup) => {
    counts.value = new Map(stalls.map(stall => [stall.id, stall.waitingDiners]))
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
          counts.value = new Map(latest.map(stall => [stall.id, stall.waitingDiners]))
        }
      } catch {
        if (!signal.aborted) counts.value = new Map()
      } finally {
        refreshing = false
      }
    }

    const timer = window.setInterval(refresh, 30_000)
    document.addEventListener('visibilitychange', refresh)
    onCleanup(() => {
      controller.abort()
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', refresh)
    })
  }, { immediate: true })

  return (stallId: number) => {
    const count = counts.value.get(stallId)
    return count == null ? '等餐人数暂不可用' : `${count} 人等餐`
  }
}
