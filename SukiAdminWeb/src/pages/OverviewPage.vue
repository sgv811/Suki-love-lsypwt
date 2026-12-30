<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import UiIcon from '../components/UiIcon.vue';
import { api } from '../api.js';
import { formatBytes } from '../format.js';

const cards = [
  ['用户总数', 'users', 'users', 'mint', '启用', 'activeUsers'],
  ['已绑定情侣', 'boundCouples', 'couples', 'violet', '待绑定', 'pendingCouples'],
  ['时间线打卡', 'timelineEntries', 'journals', 'blue', '原每日记录', 'legacyEntries'],
  ['相册', 'albums', 'albums', 'peach', '可见照片', 'readyPhotos'],
];
const pending = [
  ['待上传', 'pendingUploads', 'appUpdates', 'blue'],
  ['照片缩略图待生成', 'pendingThumbnails', 'albums', 'mint'],
  ['待清理照片', 'pendingCleanup', 'media', 'peach'],
  ['对象清理任务', 'cleanupTasks', 'serverStatus', 'violet'],
];
const summary = ref(null);
const error = ref('');
const loading = ref(false);
const readyTotal = computed(() => (summary.value?.readyVideos ?? 0) + (summary.value?.readyPhotos ?? 0));
const videoShare = computed(() => readyTotal.value ? summary.value.readyVideos / readyTotal.value * 100 : 0);
let request;

function count(value) {
  return Number(value).toLocaleString('zh-CN');
}

function display(key, format = count) {
  if (summary.value?.[key] != null) return format(summary.value[key]);
  return loading.value && !summary.value ? '…' : '—';
}

async function load() {
  const current = new AbortController();
  request = current;
  loading.value = true;
  error.value = '';
  try {
    const result = await api('overview', current.signal);
    if (!current.signal.aborted) summary.value = result;
  } catch (failure) {
    if (!current.signal.aborted) error.value = failure.message || '概览数据暂不可用。';
  } finally {
    loading.value = false;
  }
}
onMounted(load);
onUnmounted(() => request?.abort());
</script>

<template>
  <section class="overview-hero page-artwork" aria-labelledby="heading">
    <div class="hero-content">
      <h1 id="heading">数据概览</h1>
      <p>查看账号、情侣关系、打卡和媒体处理进度。</p>
      <div class="hero-actions">
        <a href="#media" class="primary-button">查看媒体</a>
        <button type="button" class="text-button" :disabled="loading" @click="load">{{ loading ? '正在刷新…' : '刷新数据' }}</button>
      </div>
    </div>
  </section>
  <p v-if="error" class="notice notice-error overview-notice" role="alert">{{ error }}</p>
  <section class="cards overview-cards" aria-label="关键数据">
    <a v-for="[label, key, route, tone, foot, footKey] in cards" :key="key" :href="'#' + route" class="metric overview-metric">
      <span class="metric-badge" :class="tone"><UiIcon :name="route" /></span>
      <span class="metric-label">{{ label }}</span>
      <strong>{{ display(key) }}</strong>
      <span class="metric-detail">{{ foot }} {{ display(footKey) }}</span>
    </a>
  </section>
  <div class="overview-grid">
    <section class="panel overview-panel" aria-labelledby="storage-heading">
      <header><h2 id="storage-heading">媒体存储</h2><a href="#media" class="text-button">查看媒体</a></header>
      <div class="storage-layout">
        <div class="distribution" :class="{ 'has-data': readyTotal }" :style="{ '--video-share': videoShare + '%' }" aria-hidden="true">
          <div><strong>{{ summary ? count(readyTotal) : '—' }}</strong><small>可用原件</small></div>
        </div>
        <dl class="storage-legend">
          <div><dt><i></i>已上传 / 全部视频</dt><dd>{{ display('readyVideos') }} / {{ display('videos') }}</dd></div>
          <div><dt><i></i>可见 / 全部照片</dt><dd>{{ display('readyPhotos') }} / {{ display('photos') }}</dd></div>
          <div><dt>原件大小</dt><dd>{{ display('readyMediaBytes', formatBytes) }}</dd></div>
          <div><dt>全部文件记录</dt><dd>{{ display('mediaFiles') }}</dd></div>
        </dl>
      </div>
    </section>
    <section class="panel overview-panel" aria-labelledby="pending-heading">
      <header><h2 id="pending-heading">媒体待处理</h2><a href="#media" class="text-button">查看列表</a></header>
      <div v-for="[label, key, icon, tone] in pending" :key="key" class="pending-row">
        <span class="metric-badge" :class="tone"><UiIcon :name="icon" /></span>
        <span>{{ label }}</span>
        <b>{{ display(key) }}</b>
      </div>
    </section>
    <section class="panel overview-panel overview-foot" aria-labelledby="accounts-heading">
      <header><h2 id="accounts-heading">账号与运行</h2></header>
      <a href="#users">停用账号 <b>{{ display('disabledUsers') }}</b></a>
      <a href="#admins">启用的管理员 <b>{{ display('admins') }}</b></a>
      <a href="#serverStatus">数据库结构版本 <b>{{ display('schemaVersion') }}</b></a>
    </section>
  </div>
</template>

<style scoped>
.overview-hero { flex:none; min-height:157px; display:flex; align-items:center; margin-bottom:12px; }
.hero-content { padding:19px 21px; max-width:70%; }
.hero-content h1 { font-size:clamp(24px,3vw,29px); }
.hero-content p { margin:6px 0 14px; color:var(--muted); font-size:13px; }
.hero-actions { display:flex; align-items:center; gap:7px; flex-wrap:wrap; }
.hero-actions .primary-button { display:inline-flex; align-items:center; }
.overview-notice { margin-bottom:12px; }
.overview-cards { grid-template-columns:repeat(4,minmax(0,1fr)); gap:11px; margin-bottom:12px; }
.overview-metric { grid-template-columns:minmax(0,1fr) 36px; column-gap:8px; align-content:start; padding:14px; }
.metric-badge { width:36px; height:36px; border-radius:10px; display:grid; place-items:center; flex:none; background:#e4f2fd; color:#186b9a; }
.overview-metric .metric-badge { grid-column:2; grid-row:1 / span 2; align-self:center; }
.metric-badge.mint { background:#dcf6ed; color:#087f73; }
.metric-badge.violet { background:#ebe9fa; color:#6559a7; }
.metric-badge.peach { background:#fff1dc; color:#a06424; }
.overview-metric strong { font-size:clamp(20px,2.2vw,28px); line-height:1.1; overflow-wrap:anywhere; }
.metric-detail { grid-column:1 / -1; color:var(--muted); font-size:11px; }
.overview-grid { display:grid; grid-template-columns:minmax(0,1.18fr) minmax(0,1fr); gap:12px; }
.overview-panel { padding:14px 17px; }
.overview-panel header { display:flex; align-items:center; justify-content:space-between; gap:8px; margin-bottom:9px; }
.overview-panel h2 { font-size:16px; }
.storage-layout { display:flex; align-items:center; gap:clamp(15px,3vw,36px); padding:10px 0 8px; }
.distribution { width:clamp(92px,12vw,126px); aspect-ratio:1; background:var(--chart-track); border-radius:50%; padding:11px; display:grid; place-items:stretch; flex:none; }
.distribution.has-data { background:conic-gradient(var(--chart-blue) var(--video-share),var(--chart-mint) 0); }
.distribution div { display:grid; align-content:center; text-align:center; border-radius:50%; background:var(--surface); line-height:1.3; }
.distribution strong { font-size:22px; }
.distribution small { color:var(--muted); font-size:11px; }
.storage-legend { flex:1; }
.storage-legend div,.pending-row { display:flex; align-items:center; gap:10px; }
.storage-legend div { justify-content:space-between; padding:8px 0; }
.storage-legend div+div { border-top:1px solid var(--line); }
.storage-legend dt { display:flex; align-items:center; gap:6px; font-size:13px; }
.storage-legend i { width:7px; height:7px; background:var(--chart-blue); border-radius:50%; flex:none; }
.storage-legend div:nth-child(2) i { background:var(--chart-mint); }
.storage-legend dd,.pending-row b { font-variant-numeric:tabular-nums; font-weight:660; }
.pending-row { min-height:40px; }
.pending-row + .pending-row { border-top:1px solid var(--line); }
.pending-row .metric-badge { width:27px; height:27px; border-radius:8px; }
.pending-row .metric-badge .icon { width:14px; height:14px; }
.pending-row b { margin-left:auto; min-width:24px; text-align:center; color:var(--ink); }
.overview-foot { grid-column:1 / -1; display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:6px 14px; }
.overview-foot header { grid-column:1 / -1; margin-bottom:0; }
.overview-foot a { display:flex; justify-content:space-between; gap:8px; background:#e9f5ff92; border:1px solid #fff8; border-radius:10px; padding:7px 9px; color:var(--muted); }
.overview-foot a:hover { color:var(--accent); background:var(--selected); }
@media(max-width:850px) { .overview-cards { grid-template-columns:repeat(2,minmax(0,1fr)); } .overview-grid { grid-template-columns:1fr; } }
@media(max-width:490px) {
  .overview-hero { min-height:148px; }
  .hero-content { padding:14px; max-width:80%; }
  .storage-layout { gap:12px; }
  .overview-foot { grid-template-columns:1fr; }
}
</style>
