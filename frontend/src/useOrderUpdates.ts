import { onMounted, onUnmounted, watch } from 'vue'

export function useOrderUpdates(endpoint: () => string, refresh: () => void) {
  let stream: EventSource | undefined
  let fallback: number | undefined
  let reconnect: number | undefined

  function pausePolling() {
    window.clearInterval(fallback)
    fallback = undefined
  }

  function startPolling() {
    fallback ??= window.setInterval(refresh, 3_000)
  }

  function stop() {
    stream?.close()
    stream = undefined
    pausePolling()
    window.clearTimeout(reconnect)
    reconnect = undefined
  }

  function connect() {
    if (document.hidden) return
    startPolling()
    if (typeof EventSource === 'undefined') return

    const source = new EventSource(`/api${endpoint()}/events`)
    stream = source
    source.onopen = () => {
      if (stream !== source) return
      pausePolling()
      refresh()
    }
    source.addEventListener('orders-changed', () => {
      if (stream === source && !document.hidden) refresh()
    })
    source.onerror = () => {
      if (stream !== source || document.hidden) return
      if (fallback === undefined) refresh()
      startPolling()
      // EventSource reconnects by itself unless the browser has closed the stream.
      if (source.readyState === EventSource.CLOSED) {
        stream = undefined
        reconnect = window.setTimeout(connect, 15_000)
      }
    }
  }

  function onVisibilityChange() {
    stop()
    if (!document.hidden) {
      refresh()
      connect()
    }
  }

  watch(endpoint, () => {
    stop()
    connect()
  })
  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibilityChange)
    connect()
  })
  onUnmounted(() => {
    stop()
    document.removeEventListener('visibilitychange', onVisibilityChange)
  })
}
