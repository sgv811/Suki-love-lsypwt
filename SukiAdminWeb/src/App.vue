<script setup>
import { defineAsyncComponent, h, onMounted, onUnmounted, reactive, ref } from 'vue';
import AdminShell from './components/AdminShell.vue';
import LoginPage from './pages/LoginPage.vue';
import OverviewPage from './pages/OverviewPage.vue';
import RecordsPage from './pages/RecordsPage.vue';
import { logout, restoreSession } from './api.js';
import { pages } from './pages/catalog.js';

const pageOptions = {
  loadingComponent: { render: () => h('p', { role: 'status' }, '正在加载…') },
  errorComponent: { render: () => h('div', { role: 'alert' }, [
    h('p', '页面加载失败。'),
    h('button', { type: 'button', class: 'primary-button', onClick: () => location.reload() }, '重新加载'),
  ]) },
};
const loadDiaryPage = () => import('./pages/DiaryPage.vue');
const loadAppUpdatesPage = () => import('./pages/AppUpdatesPage.vue');
const loadServerStatusPage = () => import('./pages/ServerStatusPage.vue');
const DiaryPage = defineAsyncComponent({ ...pageOptions, loader: loadDiaryPage });
const AppUpdatesPage = defineAsyncComponent({ ...pageOptions, loader: loadAppUpdatesPage });
const ServerStatusPage = defineAsyncComponent({ ...pageOptions, loader: loadServerStatusPage });

const profile = ref(null);
const notice = ref('');
const signingOut = ref(false);
const restoring = ref(true);
const restoreError = ref('');
const active = ref('overview');
const diaryMode = ref('calendar');
const diary = reactive({ space: '', month: '', date: '' });
const recordOptions = reactive({});
const recordCache = new Map();

function readRoute() {
  const [key] = location.hash.slice(1).split('?');
  active.value = Object.hasOwn(pages, key) ? key : 'overview';
  recordOptions[active.value] ||= { page: 1, size: 20, search: '', filters: {} };
  document.title = pages[active.value].name + ' · Suki 管理后台';
}

function signedIn(user) {
  profile.value = user;
  readRoute();
  if ('requestIdleCallback' in window && !navigator.connection?.saveData) {
    requestIdleCallback(() => {
      if (profile.value) {
        Promise.allSettled([loadDiaryPage(), loadAppUpdatesPage(), loadServerStatusPage()]);
      }
    }, { timeout: 1500 });
  }
}

function showLogin(message = '') {
  profile.value = null;
  notice.value = message;
  diaryMode.value = 'calendar';
  Object.assign(diary, { space: '', month: '', date: '' });
  Object.keys(recordOptions).forEach(key => delete recordOptions[key]);
  recordCache.clear();
  document.title = '登录 · Suki 管理后台';
}

async function signOut() {
  if (signingOut.value) return;
  signingOut.value = true;
  try {
    await logout();
    showLogin();
  } catch {
    showLogin('已退出当前页面，服务器未确认会话撤销。');
  } finally {
    signingOut.value = false;
  }
}

function onSessionEnded() {
  showLogin('后台会话已结束，请重新登录。');
}

function onHashChange() {
  if (profile.value) readRoute();
}

async function resume() {
  restoring.value = true;
  restoreError.value = '';
  try {
    const user = await restoreSession();
    if (user) signedIn(user);
    else showLogin();
  } catch (error) {
    restoreError.value = error.status ? error.message : '暂时无法连接后台，请稍后重试。';
  } finally {
    restoring.value = false;
  }
}

onMounted(() => {
  window.addEventListener('hashchange', onHashChange);
  window.addEventListener('suki-session-ended', onSessionEnded);
  resume();
});
onUnmounted(() => {
  window.removeEventListener('hashchange', onHashChange);
  window.removeEventListener('suki-session-ended', onSessionEnded);
});
</script>

<template>
  <section v-if="restoring || restoreError" class="login" aria-label="后台会话">
    <div class="login-panel">
      <p role="status">{{ restoring ? '正在恢复登录…' : restoreError }}</p>
      <button v-if="restoreError" class="primary-button" type="button" @click="resume">重试</button>
    </div>
  </section>
  <LoginPage v-else-if="!profile" :notice="notice" @signed-in="signedIn" />
  <AdminShell v-else :active="active" :username="profile.username" :signing-out="signingOut" @logout="signOut">
    <div :key="active" class="route-content">
      <OverviewPage v-if="active === 'overview'" />
      <AppUpdatesPage v-else-if="active === 'appUpdates'" />
      <ServerStatusPage v-else-if="active === 'serverStatus'" />
      <template v-else>
        <div v-if="active === 'journals'" class="diary-tabs" role="group" aria-label="日记视图">
          <button type="button" :aria-pressed="diaryMode === 'calendar'" @click="diaryMode = 'calendar'">日历</button>
          <button type="button" :aria-pressed="diaryMode === 'records'" @click="diaryMode = 'records'">日记记录</button>
        </div>
        <DiaryPage v-if="active === 'journals' && diaryMode === 'calendar'"
                   v-model:space="diary.space" v-model:month="diary.month" v-model:date="diary.date" />
        <RecordsPage v-else :view-key="active" :cache="recordCache" v-model:options="recordOptions[active]" />
      </template>
    </div>
  </AdminShell>
</template>
