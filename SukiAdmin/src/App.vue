<script setup>
import { onMounted, ref } from 'vue'
import { adminApi } from './api/admin'
import { authApi } from './api/auth'
import { navigation } from './router/routes'
import { useHashRoute } from './composables/useHashRoute'
const { current, page } = useHashRoute()
const session = ref(null)
const checking = ref(true)
const busy = ref(false)
const error = ref('')
const credentials = ref({ username: '', password: '' })
async function loadSession() { session.value = await adminApi.getSession() }
async function login() {
  busy.value = true; error.value = ''
  try {
    await authApi.login(credentials.value)
    await loadSession(); credentials.value.password = ''
  } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
async function logout() {
  busy.value = true; error.value = ''
  try {
    await authApi.logout()
    session.value = null
  } catch (failure) { error.value = failure.message } finally { busy.value = false }
}
onMounted(async () => {
  try { await loadSession() } catch { /* 登录页作为默认入口。 */ } finally { checking.value = false }
})
</script>

<template>
  <div v-if="checking" class="login-shell"><p role="status">正在检查登录状态…</p></div>
  <main v-else-if="!session" class="login-shell">
    <form class="card login" @submit.prevent="login">
      <span class="brand-icon" aria-hidden="true">♡</span><h1>Suki 管理后台</h1><p>使用后台管理员账号登录</p>
      <label>账号<input v-model.trim="credentials.username" autocomplete="username" required></label>
      <label>密码<input v-model="credentials.password" type="password" autocomplete="current-password" required></label>
      <p v-if="error" class="failure" role="alert">{{ error }}</p>
      <button :disabled="busy">{{ busy ? '正在登录…' : '登录后台' }}</button>
    </form>
  </main>
  <div v-else class="shell">
    <aside class="sidebar">
      <a class="brand" href="#home"><span class="brand-icon" aria-hidden="true">♡</span><span><strong>Suki</strong><small>管理后台</small></span></a>
      <nav aria-label="后台导航">
        <a v-for="item in navigation" :key="item.id" :href="'#' + item.id" :aria-current="item.id === current ? 'page' : undefined">
          <span aria-hidden="true">{{ item.icon }}</span>{{ item.label }}
        </a>
      </nav>
      <div class="account"><span class="avatar">{{ session.username.slice(0, 1).toUpperCase() }}</span>
        <div><strong>{{ session.username }}</strong><small>管理员</small></div>
        <button class="plain" :disabled="busy" @click="logout">退出</button>
      </div>
    </aside>
    <main class="workspace">
      <header class="page-heading"><div><h1>{{ page.title }}</h1><p>{{ page.description }}</p></div></header>
      <div class="page-content">
        <p v-if="error" class="failure" role="alert">{{ error }}</p>
        <component :is="page.component" :csrf-token="session.csrfToken" />
      </div>
    </main>
  </div>
</template>
