<script setup>
import { ref } from 'vue';
import { login } from '../api.js';
import UiIcon from '../components/UiIcon.vue';

defineProps({ notice: String });
const emit = defineEmits(['signed-in']);
const username = ref('');
const password = ref('');
const busy = ref(false);
const error = ref('');

async function submit() {
  if (busy.value) return;
  busy.value = true;
  error.value = '';
  try {
    emit('signed-in', await login(username.value, password.value));
  } catch (failure) {
    error.value = failure.message || '登录失败，请稍后重试。';
  } finally {
    password.value = '';
    busy.value = false;
  }
}
</script>

<template>
  <section class="login" aria-labelledby="login-title">
    <form class="login-panel" @submit.prevent="submit">
      <div class="login-brand"><span class="mark" aria-hidden="true"><UiIcon name="couples" /></span><strong>Suki</strong></div>
      <h1 id="login-title">后台登录</h1>
      <label>账号<input v-model.trim="username" autocomplete="username" required maxlength="32" :disabled="busy"></label>
      <label>密码<input v-model="password" type="password" autocomplete="current-password" required :disabled="busy"></label>
      <p v-if="error || notice" class="notice" :class="{ 'notice-error': error }" role="alert">{{ error || notice }}</p>
      <button type="submit" class="primary-button" :disabled="busy">{{ busy ? '登录中…' : '登录' }}</button>
    </form>
  </section>
</template>
