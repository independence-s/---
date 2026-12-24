<script setup lang="ts">
import { onMounted, ref } from 'vue'

const message = ref('')
const checking = ref(false)

async function checkConnection() {
  checking.value = true
  message.value = '正在检查连接…'

  try {
    const response = await fetch('/api/health', {
      headers: { Accept: 'application/json' },
      signal: AbortSignal.timeout(8000),
    })
    const data: { status?: string } = await response.json()

    if (response.ok && data.status === 'UP') {
      message.value = '后端和数据库连接正常'
    } else if (data.status === 'DOWN' || data.status === 'OUT_OF_SERVICE') {
      message.value = '已连接后端，请检查 MySQL 和数据库配置'
    } else {
      message.value = '后端健康检查返回异常'
    }
  } catch {
    message.value = '无法完成检查，请确认后端已启动'
  } finally {
    checking.value = false
  }
}

onMounted(checkConnection)
</script>

<template>
  <main class="panel">
    <h1>信大食堂订餐</h1>
    <p role="status">{{ message }}</p>
    <button type="button" :disabled="checking" @click="checkConnection">
      检查连接
    </button>
  </main>
</template>

<style>
:root {
  font-family: system-ui, "Microsoft YaHei", sans-serif;
  color: #19241c;
  background: #f4f7f1;
}

body {
  margin: 0;
}

.panel {
  box-sizing: border-box;
  max-width: 32rem;
  margin: clamp(2rem, 14vh, 9rem) auto 0;
  padding: 0 1.5rem;
}

h1 {
  margin: 0 0 1.25rem;
  font-size: clamp(1.8rem, 6vw, 2.6rem);
  line-height: 1.2;
}

p {
  min-height: 1.5em;
  line-height: 1.5;
}

button {
  min-height: 2.75rem;
  border: 0;
  border-radius: 0.45rem;
  padding: 0 1rem;
  background: #28543e;
  color: #fff;
  font: inherit;
  cursor: pointer;
}

button:focus-visible {
  outline: 2px solid #28543e;
  outline-offset: 4px;
}

button:disabled {
  opacity: 0.7;
  cursor: wait;
}
</style>
