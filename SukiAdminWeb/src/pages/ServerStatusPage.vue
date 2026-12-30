<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { api } from '../api.js';
import { formatBytes } from '../format.js';
import { pages } from './catalog.js';

const REFRESH_MS = 30_000;
const snapshot = ref(null);
const pending = ref(false);
const error = ref('');
let request;
let timer;

const dateTime = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'medium', hourCycle: 'h23' });
const number = new Intl.NumberFormat('zh-CN', { maximumFractionDigits: 1 });
const showNumber = value => value == null ? '—' : number.format(value);
const showPercent = value => value == null ? '—' : showNumber(value) + '%';

function percentage(value, total = 100) {
  return Number.isFinite(value) && total > 0 ? Math.max(0, Math.min(100, value / total * 100)) : null;
}

function uptime(ms) {
  const minutes = Math.floor(ms / 60_000);
  if (minutes === 0) return '不足 1 分钟';
  const hours = Math.floor(minutes / 60);
  const days = Math.floor(hours / 24);
  return (days ? days + ' 天 ' : '') + (hours ? hours % 24 + ' 小时 ' : '') + minutes % 60 + ' 分钟';
}

function capacity(label, value) {
  return { label, value: percentage(value?.usedBytes, value?.totalBytes ?? 0),
    detail: value ? `${formatBytes(value.usedBytes)} / ${formatBytes(value.totalBytes)}` : '' };
}

const usage = computed(() => {
  if (!snapshot.value) return [];
  const { host, jvm, database } = snapshot.value;
  const pool = database.pool;
  return [
    { label: '系统 CPU', value: percentage(host.cpuPercent), detail: `${host.processors} 个可用逻辑处理器` },
    { label: 'Java 进程 CPU', value: percentage(jvm.cpuPercent), detail: 'Suki 后端进程' },
    capacity('系统内存', host.memory),
    capacity('应用目录所在磁盘', host.disk),
    capacity('JVM 堆内存', jvm.heap),
    { label: '数据库连接池', value: percentage(pool?.active, pool?.max ?? 0),
      detail: pool ? `${pool.active} 条使用中 / 上限 ${pool.max} 条` : '' },
  ];
});

const poolSegments = computed(() => {
  const pool = snapshot.value?.database.pool;
  if (!pool?.max) return null;
  const active = percentage(pool.active, pool.max);
  return { active, idle: Math.min(100 - active, percentage(pool.idle, pool.max)) };
});

function schedule() {
  clearTimeout(timer);
  if (!document.hidden) timer = setTimeout(load, REFRESH_MS);
}

async function load() {
  if (pending.value || document.hidden) return;
  clearTimeout(timer);
  const current = new AbortController();
  request = current;
  pending.value = true;
  error.value = '';
  try {
    const result = await api('server-status', current.signal);
    if (!current.signal.aborted) snapshot.value = result;
  } catch (failure) {
    if (!current.signal.aborted) error.value = failure.message || '暂时无法读取服务器状态。';
  } finally {
    if (!current.signal.aborted) {
      pending.value = false;
      schedule();
    }
  }
}

function onVisibility() {
  if (document.hidden) clearTimeout(timer);
  else load();
}

onMounted(() => {
  document.addEventListener('visibilitychange', onVisibility);
  load();
});
onUnmounted(() => {
  document.removeEventListener('visibilitychange', onVisibility);
  clearTimeout(timer);
  request?.abort();
});
</script>

<template>
  <section class="page-header page-artwork status-header" aria-labelledby="heading">
    <h1 id="heading">{{ pages.serverStatus.name }}</h1>
    <p>{{ pages.serverStatus.description }}</p>
    <div class="status-tools">
      <button type="button" class="primary-button" :disabled="pending" @click="load">{{ pending ? '刷新中…' : '刷新采样' }}</button>
      <small>页面可见时每 30 秒刷新</small>
    </div>
  </section>
  <p v-if="error" class="notice notice-error status-notice" role="alert">{{ error }}{{ snapshot ? ' 当前显示上次采样。' : '' }}</p>
  <p v-if="!snapshot && !error" class="notice" role="status">{{ pending ? '正在读取服务器状态…' : '暂无服务器采样' }}</p>
  <template v-if="snapshot">
    <section class="cards status-summary" aria-label="服务状态">
      <div class="metric">
        <span class="metric-label">Suki 后端</span>
        <span class="status" :class="error ? 'attention' : 'good'">{{ error ? '最近刷新失败' : '已响应' }}</span>
        <p>运行 {{ uptime(snapshot.jvm.uptimeMs) }}</p>
        <small>采样 {{ dateTime.format(new Date(snapshot.sampledAt)) }}（本地时间）</small>
      </div>
      <div class="metric">
        <span class="metric-label">MySQL</span>
        <span class="status" :class="snapshot.database.reachable ? 'good' : 'attention'">{{ snapshot.database.reachable ? '可连接' : '探测失败' }}</span>
        <p>连接与探测耗时 {{ showNumber(snapshot.database.probeMs) }} ms</p>
      </div>
      <div class="metric">
        <span class="metric-label">操作系统</span>
        <b>{{ snapshot.host.os }} · {{ snapshot.host.architecture }}</b>
        <p>{{ snapshot.host.osVersion }} · Java {{ snapshot.jvm.javaVersion }}</p>
      </div>
    </section>
    <section class="status-section" aria-labelledby="usage-heading">
      <h2 id="usage-heading">资源利用率</h2>
      <div class="cards usage-grid">
        <div v-for="metric in usage" :key="metric.label" class="metric usage-card">
          <div class="utilization-ring" :class="{ warning: metric.value >= 75, critical: metric.value >= 90 }"
               :style="{ '--rate': (metric.value ?? 0) + '%' }" :role="metric.value == null ? undefined : 'meter'"
               :aria-label="metric.label" :aria-valuemin="metric.value == null ? undefined : 0"
               :aria-valuemax="metric.value == null ? undefined : 100" :aria-valuenow="metric.value"
               :aria-valuetext="metric.value == null ? undefined : showPercent(metric.value)">
            <strong>{{ showPercent(metric.value) }}</strong>
          </div>
          <div class="usage-description">
            <h3>{{ metric.label }}</h3>
            <p>{{ metric.detail || '暂无可用数据' }}</p>
          </div>
        </div>
      </div>
    </section>
    <section class="status-section" aria-labelledby="runtime-heading">
      <h2 id="runtime-heading">运行详情</h2>
      <div class="runtime-grid">
        <div class="panel runtime-card">
          <h3>系统与 JVM</h3>
          <dl>
            <div><dt>启动时间</dt><dd>{{ dateTime.format(new Date(snapshot.jvm.startedAt)) }}</dd></div>
            <div><dt>系统 1 分钟负载</dt><dd>{{ showNumber(snapshot.host.loadAverage) }}</dd></div>
            <div><dt>堆内存已分配</dt><dd>{{ formatBytes(snapshot.jvm.heapCommittedBytes) }} / {{ formatBytes(snapshot.jvm.heap.totalBytes) }}</dd></div>
            <div v-if="snapshot.jvm.heap.totalBytes > 0" class="runtime-graph" aria-hidden="true">
              <span :style="{ width: percentage(snapshot.jvm.heapCommittedBytes, snapshot.jvm.heap.totalBytes) + '%' }"></span>
            </div>
            <div><dt>非堆内存已用</dt><dd>{{ formatBytes(snapshot.jvm.nonHeapUsedBytes) }}</dd></div>
            <div><dt>JVM 线程数 / 峰值</dt><dd>{{ snapshot.jvm.threads }} / {{ snapshot.jvm.peakThreads }}</dd></div>
            <div v-if="snapshot.jvm.peakThreads > 0" class="runtime-graph" aria-hidden="true">
              <span :style="{ width: percentage(snapshot.jvm.threads, snapshot.jvm.peakThreads) + '%' }"></span>
            </div>
          </dl>
        </div>
        <div class="panel runtime-card">
          <h3>数据库连接池</h3>
          <div v-if="poolSegments" class="runtime-graph pool-graph" aria-hidden="true">
            <span :style="{ width: poolSegments.active + '%' }"></span>
            <span class="pool-idle" :style="{ width: poolSegments.idle + '%' }"></span>
          </div>
          <dl v-if="snapshot.database.pool">
            <div><dt><i class="pool-key"></i>使用中连接</dt><dd>{{ snapshot.database.pool.active }}</dd></div>
            <div><dt><i class="pool-key pool-idle"></i>空闲连接</dt><dd>{{ snapshot.database.pool.idle }}</dd></div>
            <div><dt>已建立 / 上限</dt><dd>{{ snapshot.database.pool.total }} / {{ snapshot.database.pool.max }}</dd></div>
            <div><dt>等待连接的线程</dt><dd>{{ snapshot.database.pool.waiting }}</dd></div>
          </dl>
          <p v-else>暂无连接池数据</p>
        </div>
      </div>
    </section>
  </template>
</template>

<style scoped>
.status-tools { display:flex; align-items:center; gap:12px; margin-top:12px; flex-wrap:wrap; }
.status-summary p,.status-summary small,.runtime-card p { color:var(--muted); }
.status-tools small { color: var(--quiet); }
.status-notice { margin-bottom:12px; }
.status-summary,.usage-grid { margin-bottom:12px; }
.status-summary, .usage-grid { grid-template-columns: repeat(auto-fit, minmax(min(185px, 100%), 1fr)); }
.status-summary .status { justify-self: start; }
.status-section { flex: none; }
.status-section h2 { font-size: 16px; margin-bottom: 8px; }
.usage-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
.usage-card { display:flex; align-items:center; gap:12px; min-height:100px; }
.usage-card:nth-child(2) { --metric-tone:#79bacd; }
.usage-card:nth-child(4),.usage-card:nth-child(6) { --metric-tone:var(--chart-mint); }
.usage-card:nth-child(5) { --metric-tone:#7b90d8; }
.usage-description { min-width:0; }
.usage-description h3 { font-size:14px; line-height:1.3; margin:0 0 5px; }
.usage-card p { color: var(--muted); font-size: 12px; }
.utilization-ring {
  --ring-color:var(--metric-tone,var(--chart-blue));
  width:69px;
  aspect-ratio:1;
  flex:none;
  display:grid;
  place-items:center;
  position:relative;
  isolation:isolate;
  border-radius:50%;
  background:conic-gradient(var(--ring-color) var(--rate),var(--chart-track) 0);
}
.utilization-ring::before { content:""; position:absolute; inset:7px; border-radius:50%; background:var(--surface); z-index:-1; }
.utilization-ring strong { font-size:17px; letter-spacing:-.025em; }
.utilization-ring.warning { --ring-color:#c99244; }
.utilization-ring.critical { --ring-color:#c34c6d; }
.runtime-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.runtime-card { padding: 14px 18px; }
.runtime-card h3 { font-size: 14px; margin: 0 0 6px; }
.runtime-card dl div { display: flex; justify-content: space-between; gap: 12px; padding: 7px 0; }
.runtime-card dl div + div { border-top: 1px solid var(--line); }
.runtime-card dd { text-align: right; font-variant-numeric: tabular-nums; }
.runtime-graph, .runtime-card dl .runtime-graph {
  display:flex; gap:0; height:9px; border:0; border-radius:6px; padding:0; overflow:hidden; background:var(--chart-track);
}
.runtime-graph span, .pool-key { background:var(--chart-blue); }
.runtime-card dl .runtime-graph { margin:0 0 9px; }
.pool-graph { margin:12px 0 7px; }
.pool-graph .pool-idle, .pool-key.pool-idle { background:var(--chart-mint); }
.pool-key { display:inline-block; width:8px; height:8px; border-radius:50%; margin-right:6px; }
@media (max-width: 760px) { .usage-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 520px) {
  .runtime-grid { grid-template-columns:1fr; }
  .usage-card { flex-direction:column; text-align:center; gap:9px; min-height:130px; }
  .utilization-ring { width:64px; }
  .utilization-ring strong { font-size:15px; }
}
</style>
