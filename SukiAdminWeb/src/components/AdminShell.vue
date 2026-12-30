<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import UiIcon from './UiIcon.vue';
import AccountAvatar from './AccountAvatar.vue';
import { api } from '../api.js';
import { groups, pages } from '../pages/catalog.js';

const props = defineProps({
  active: { type: String, required: true },
  username: { type: String, required: true },
  signingOut: Boolean,
});
defineEmits(['logout']);
const collapsed = ref(false);
const drawer = ref(false);
const mobile = ref(false);
const toggle = ref(null);
const menu = ref(null);
const avatarUrl = ref(null);
const indicatorY = ref(null);
const breakpoint = matchMedia('(max-width: 700px)');
const group = computed(() => groups.find(([, keys]) => keys.includes(props.active))[0]);
const avatarRequest = new AbortController();

function positionIndicator() {
  const navigation = menu.value;
  const activeLink = navigation?.querySelector('[aria-current="page"]');
  if (activeLink) {
    indicatorY.value = Math.round(activeLink.getBoundingClientRect().top - navigation.getBoundingClientRect().top + navigation.scrollTop);
  }
}

watch([() => props.active, collapsed], positionIndicator, { flush: 'post' });

function syncViewport() {
  if (mobile.value !== breakpoint.matches) {
    mobile.value = breakpoint.matches;
    drawer.value = false;
  }
  nextTick(positionIndicator);
}

function closeMenu() {
  if (!drawer.value) return;
  drawer.value = false;
  nextTick(() => toggle.value?.focus());
}

function openMenu() {
  drawer.value = true;
  nextTick(() => menu.value?.querySelector('[aria-current="page"]')?.focus());
}

function toggleSidebar() {
  if (mobile.value !== breakpoint.matches) syncViewport();
  if (mobile.value) {
    if (drawer.value) closeMenu();
    else openMenu();
    return;
  }
  collapsed.value = !collapsed.value;
  try { localStorage.setItem('suki-admin-sidebar', String(collapsed.value)); } catch {}
}

function escape(event) {
  if (event.key === 'Escape' && !document.querySelector('dialog[open]')) closeMenu();
}

onMounted(() => {
  try { collapsed.value = localStorage.getItem('suki-admin-sidebar') === 'true'; } catch {}
  syncViewport();
  breakpoint.addEventListener('change', syncViewport);
  document.addEventListener('keydown', escape);
  api('avatars/me', avatarRequest.signal).then(result => {
    if (!avatarRequest.signal.aborted) avatarUrl.value = result.url;
  }).catch(() => {});
});
onUnmounted(() => {
  avatarRequest.abort();
  breakpoint.removeEventListener('change', syncViewport);
  document.removeEventListener('keydown', escape);
});
</script>

<template>
  <div class="shell" :class="{ collapsed, 'drawer-open': drawer }">
    <aside id="sidebar" class="sidebar" :inert="mobile && !drawer">
      <a class="brand" href="#overview" aria-label="Suki 管理后台概览" @click="closeMenu">
        <span class="mark" aria-hidden="true"><UiIcon name="couples" /></span>
        <span class="brand-copy"><span class="wordmark">Suki</span> <small>管理后台</small></span>
      </a>
      <nav ref="menu" class="navigation" aria-label="后台菜单">
        <span v-if="indicatorY != null" class="nav-indicator" aria-hidden="true" :style="{ '--nav-y': indicatorY + 'px' }"></span>
        <div v-for="[label, links] in groups" :key="label" class="nav-group">
          <a v-for="key in links" :key="key" :href="'#' + key" class="nav-link"
             :aria-current="key === active ? 'page' : undefined" :aria-label="pages[key].name"
             :title="pages[key].name" @click="closeMenu">
            <UiIcon :name="key" /><span class="nav-text">{{ pages[key].name }}</span>
          </a>
        </div>
      </nav>
      <div class="sidebar-footer">
        <button type="button" class="nav-link" aria-controls="sidebar"
                :aria-expanded="mobile ? drawer : !collapsed"
                :aria-label="collapsed && !mobile ? '展开侧栏' : '收起侧栏'" @click="toggleSidebar">
          <UiIcon name="panel" /><span class="nav-text">{{ collapsed && !mobile ? '展开侧栏' : '收起侧栏' }}</span>
        </button>
      </div>
    </aside>
    <button type="button" class="nav-scrim" tabindex="-1" aria-label="关闭菜单" @click="closeMenu"></button>
    <div class="stage" :inert="mobile && drawer">
      <header class="topbar">
        <div class="top-start">
          <button ref="toggle" type="button" class="menu-toggle icon-button"
                  :aria-label="(mobile ? drawer : !collapsed) ? '收起侧栏' : '展开侧栏'"
                  aria-controls="sidebar" :aria-expanded="mobile ? drawer : !collapsed" @click="toggleSidebar"><UiIcon name="panel" /></button>
          <div class="breadcrumbs" aria-label="当前位置">
            <span>{{ group }}</span><UiIcon name="right" /><span class="current">{{ pages[active].name }}</span>
          </div>
        </div>
        <div class="identity">
          <AccountAvatar :url="avatarUrl" />
          <span id="account-name">{{ username }}</span>
          <button type="button" class="text-button" :disabled="signingOut" @click="$emit('logout')">退出</button>
        </div>
      </header>
      <main :class="{ 'scrolling-main': ['appUpdates', 'overview', 'serverStatus'].includes(active) }">
        <header v-if="active !== 'overview' && active !== 'serverStatus'" class="page-header page-artwork">
          <h1 id="heading">{{ pages[active].name }}</h1>
          <p>{{ pages[active].description }}</p>
        </header>
        <slot />
      </main>
    </div>
  </div>
</template>
