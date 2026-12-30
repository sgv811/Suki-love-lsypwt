<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, shallowRef } from 'vue';
import { api, requestId } from '../api.js';
import { previewLinks } from '../media.js';
import { pages } from './catalog.js';
import UiIcon from '../components/UiIcon.vue';
import UiSelect from '../components/UiSelect.vue';
import RecordValue from '../components/RecordValue.vue';
import RecordsPagination from '../components/RecordsPagination.vue';
import MediaPreview from '../components/MediaPreview.vue';
import MediaThumbnail from '../components/MediaThumbnail.vue';
import AlbumPhotos from '../components/AlbumPhotos.vue';

const props = defineProps({ viewKey: { type: String, required: true }, cache: { type: Map, required: true } });
const CACHE_MS = 15_000;
const options = defineModel('options', { type: Object, required: true });
const view = computed(() => pages[props.viewKey]);
const items = shallowRef([]);
const total = ref(0);
const loading = ref(true);
const failure = ref('');
const covers = ref({});
const avatars = shallowRef({});
const scroll = ref(null);
const search = ref(null);
const details = ref(null);
const preview = ref(null);
const selected = ref(null);
const grantAmount = ref(null);
const grantReason = ref('');
const grantBusy = ref(false);
const grantFailure = ref('');
const grantMessage = ref('');
const grantInput = ref(null);
let pendingGrant;
let request;
let debounce;

function showPage(entry, query) {
  const { result, links, thumbnails } = entry;
  items.value = result.items;
  options.value = { ...query, page: result.page, size: result.size };
  total.value = result.total;
  covers.value = { ...links };
  avatars.value = thumbnails ?? {};
  if (scroll.value) scroll.value.scrollTop = 0;
}

function accountId(row) {
  return row.accountId ?? row.userId;
}

async function loadAvatars(entry, signal) {
  if (entry.thumbnails || !view.value.columns.some(column => column.type === 'account')) return;
  const ids = [...new Set(entry.result.items.map(accountId).filter(id => id != null).map(String))];
  if (!ids.length) return;
  try {
    const thumbnails = await api('avatars/thumbnails', signal, ids);
    if (!signal.aborted) {
      entry.thumbnails = thumbnails;
      avatars.value = thumbnails;
    }
  } catch {
    // Keep the default icons if the thumbnails are unavailable.
  }
}

function mediaRef(row) {
  if (view.value.preview === 'album') return { id: row.coverId, type: 'PHOTO' };
  return { id: row.fileId, type: view.value.preview === 'video' ? 'VIDEO' : row.type };
}

function loadable(row) {
  return Boolean(mediaRef(row).id && row.status !== 'PENDING' && row.status !== 'CLEANUP');
}

function actionLabel(row) {
  return mediaRef(row).type === 'VIDEO' ? '播放视频' : '查看照片原图';
}

function coverKey(row) {
  const { type, id } = mediaRef(row);
  return type + ':' + id;
}

const hasFilters = computed(() => options.value.search || Object.values(options.value.filters).some(Boolean));
const detailName = computed(() => {
  const row = selected.value;
  if (!row) return '';
  if (props.viewKey === 'journals') return [row.logDate, row.slotLabel].filter(Boolean).join(' · ');
  if (props.viewKey === 'media') return row.type === 'VIDEO' ? '视频文件' : '照片文件';
  return row.name || row.nickname || row.username || row[view.value.columns[0].key];
});
const detailColumns = computed(() => {
  const row = selected.value;
  if (!row) return [];
  return [...view.value.columns, ...(view.value.details ?? [])].filter(({ key }) => {
    if (props.viewKey === 'media') return key !== (row.type === 'VIDEO' ? 'albumId' : 'durationMs');
    if (props.viewKey === 'points') return key !== (row.kind === 'ADMIN_GRANT' ? 'checkInKey' : 'adminId');
    if (props.viewKey === 'journals' && row.timelineMode === 'LEGACY') return key !== 'slotLabel';
    return true;
  });
});

function setOptions(patch, delay = 0) {
  const next = { ...options.value, ...patch };
  options.value = next;
  clearTimeout(debounce);
  request?.abort();
  if (delay) {
    loading.value = true;
    debounce = setTimeout(() => load(next), delay);
  }
  else load(next);
}

async function load(query = options.value) {
  request?.abort();
  const current = new AbortController();
  request = current;
  const params = new URLSearchParams({ page: query.page, size: query.size, q: query.search });
  for (const [key, value] of Object.entries(query.filters)) {
    if (value) params.set(key, value);
  }
  params.sort();
  const key = params.toString();
  const cached = props.cache.get(props.viewKey);
  failure.value = '';
  if (cached?.key === key && Date.now() - cached.time < CACHE_MS) {
    showPage(cached, query);
    loading.value = false;
    if (view.value.preview && !cached.links) loadCovers(cached, current.signal);
    loadAvatars(cached, current.signal);
    return;
  }
  loading.value = true;
  try {
    const result = await api('records/' + props.viewKey + '?' + key, current.signal);
    if (current.signal.aborted) return;
    params.set('page', result.page);
    params.set('size', result.size);
    const entry = { key: params.toString(), time: Date.now(), result, links: null, thumbnails: null };
    props.cache.set(props.viewKey, entry);
    showPage(entry, query);
    if (view.value.preview) loadCovers(entry, current.signal);
    loadAvatars(entry, current.signal);
  } catch (error) {
    if (!current.signal.aborted) {
      items.value = [];
      covers.value = {};
      avatars.value = {};
      failure.value = error.message || '列表暂不可用。';
    }
  } finally {
    if (request === current && !current.signal.aborted) loading.value = false;
  }
}

async function loadCovers(entry, signal) {
  const rows = entry.result.items;
  const refs = [...new Map(rows.filter(loadable).map(row => [coverKey(row), mediaRef(row)])).values()];
  if (!refs.length) return;
  try {
    const result = await previewLinks(refs, signal);
    if (!signal.aborted) {
      entry.links = result;
      covers.value = { ...result };
    }
  } catch {
    // The list remains usable if a preview is unavailable.
  }
}

function clearFilters() {
  setOptions({ search: '', filters: {}, page: 1 });
  search.value?.focus();
}

async function openDetails(row, focusGrant = false) {
  selected.value = row;
  grantAmount.value = null;
  grantReason.value = '';
  grantFailure.value = '';
  grantMessage.value = '';
  await nextTick();
  details.value?.showModal();
  if (focusGrant) grantInput.value?.focus();
}

async function grantPoints() {
  if (grantBusy.value || props.viewKey !== 'users' || !selected.value) return;
  const userId = selected.value.userId;
  const amount = Number(grantAmount.value);
  const reason = grantReason.value.trim();
  grantFailure.value = '';
  grantMessage.value = '';
  if (!Number.isInteger(amount) || amount < 1 || amount > 2147483647 || Array.from(reason).length > 200) {
    grantFailure.value = '积分必须是正整数，发放理由最多 200 字。';
    return;
  }
  if (pendingGrant?.userId !== userId || pendingGrant.amount !== amount || pendingGrant.reason !== reason) {
    pendingGrant = { userId, amount, reason, requestId: requestId() };
  }
  grantBusy.value = true;
  try {
    const result = await api('users/' + encodeURIComponent(userId) + '/points/grants', undefined,
      { amount, reason, requestId: pendingGrant.requestId });
    props.cache.delete('users');
    props.cache.delete('points');
    items.value = items.value.map(row => row.userId === userId ? { ...row, points: result.balance } : row);
    selected.value = { ...selected.value, points: result.balance };
    grantAmount.value = null;
    grantReason.value = '';
    pendingGrant = undefined;
    grantMessage.value = '已发放 ' + amount + ' 分';
  } catch (error) {
    grantFailure.value = error.message || '发放失败，请重试。';
  } finally {
    grantBusy.value = false;
  }
}

function closeDetails(event) {
  if (grantBusy.value || event.target !== details.value) return;
  const { left, right, top, bottom } = details.value.getBoundingClientRect();
  if (event.clientX < left || event.clientX >= right || event.clientY < top || event.clientY >= bottom) {
    details.value.close();
  }
}

function rowKey(row) {
  if (props.viewKey === 'journals') return [row.coupleId, row.userId, row.logDate, row.timelineMode, row.slotIndex].join(':');
  if (row.fileId) return coverKey(row);
  return row.entryId || row.userId || row.coupleId || row.albumId || row.sessionId;
}

onMounted(() => load());
onUnmounted(() => {
  clearTimeout(debounce);
  request?.abort();
});
</script>

<template>
  <section class="panel records-panel" aria-labelledby="heading">
    <div class="toolbar">
      <label class="field">
        <UiIcon name="search" />
        <input ref="search" type="search" autocomplete="off" maxlength="100"
               :placeholder="view.search" :aria-label="view.search" :value="options.search"
               @input="setOptions({ search: $event.target.value, page: 1 }, 250)">
      </label>
      <div class="filters">
        <UiSelect v-for="{ key, label, choices } in view.filters" :key="key" :label="label"
                  :choices="[['', label], ...Object.entries(choices)]" :model-value="options.filters[key] || ''"
                  @update:model-value="value => setOptions({ filters: { ...options.filters, [key]: value }, page: 1 })" />
        <button v-if="hasFilters" type="button" class="text-button" @click="clearFilters">清除筛选</button>
      </div>
    </div>
    <div ref="scroll" class="table-scroll" tabindex="0" role="region" aria-label="表格滚动区域" :aria-busy="loading">
      <table :class="{ 'with-media': view.preview }" aria-labelledby="heading">
        <thead>
          <tr>
            <th v-if="view.preview" class="preview-heading" scope="col">预览</th>
            <th v-for="column in view.columns" :key="column.key" scope="col">{{ column.label }}</th>
            <th scope="col">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in items" :key="rowKey(row)">
            <td v-if="view.preview" class="thumbnail-cell">
              <MediaThumbnail :url="covers[coverKey(row)]?.url" :type="mediaRef(row).type" :actionable="loadable(row)"
                              :label="actionLabel(row)" @open="preview.show(mediaRef(row))" @unavailable="delete covers[coverKey(row)]" />
            </td>
            <td v-for="(column, index) in view.columns" :key="column.key"
                :class="index === 0 ? 'primary-cell' : ['num', 'signed', 'bytes', 'time'].includes(column.type) ? 'num' : ''">
              <RecordValue :column="column" :value="row[column.key]" :avatar-url="avatars[accountId(row)]" />
            </td>
            <td>
              <button type="button" class="detail-button"
                      :aria-label="'查看 ' + row[view.columns[0].key] + ' 的详情'" @click="openDetails(row)">
                详情 <UiIcon name="right" />
              </button>
              <button v-if="viewKey === 'users'" type="button" class="text-button"
                      @click="openDetails(row, true)">发放积分</button>
            </td>
          </tr>
          <tr v-if="!items.length">
            <td class="empty" :colspan="view.columns.length + (view.preview ? 2 : 1)">
              {{ loading ? '加载中…' : failure || '没有符合条件的记录' }}
              <button v-if="failure" type="button" class="text-button" @click="load()">重试</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <RecordsPagination :page="options.page" :size="options.size" :total="total" :loading="loading" :error="!!failure"
                       @change="(page, size) => setOptions({ page, size })" />
  </section>

  <dialog ref="details" class="overlay-dialog detail-drawer" aria-labelledby="detail-title"
          @click="closeDetails" @close="selected = null" @cancel="grantBusy && $event.preventDefault()">
    <div class="drawer-title">
      <h2 id="detail-title">{{ view.name }}详情</h2>
      <form method="dialog"><button type="submit" class="icon-button" aria-label="关闭详情" :disabled="grantBusy"><UiIcon name="close" /></button></form>
    </div>
    <div v-if="selected" class="drawer-body">
      <h3 class="detail-name">{{ detailName }}</h3>
      <div v-if="view.preview && loadable(selected) && viewKey !== 'albums'" class="detail-media">
        <MediaThumbnail :url="covers[coverKey(selected)]?.url" :type="mediaRef(selected).type" actionable
                        :label="actionLabel(selected)" @open="preview.show(mediaRef(selected))"
                        @unavailable="delete covers[coverKey(selected)]" />
        <button type="button" class="text-button" @click="preview.show(mediaRef(selected))">{{ actionLabel(selected) }}</button>
      </div>
      <dl>
        <div v-for="column in detailColumns" :key="column.key" class="drawer-row">
          <dt>{{ column.label }}</dt><dd :class="{ 'prose-field': ['note', 'reason'].includes(column.key) }"><RecordValue :column="column" :value="selected[column.key]" :avatar-url="avatars[accountId(selected)]" /></dd>
        </div>
      </dl>
      <AlbumPhotos v-if="viewKey === 'albums'" :key="selected.albumId" :album-id="selected.albumId" @open="preview.show($event)" />
      <form v-if="viewKey === 'users'" class="points-grant" @submit.prevent="grantPoints">
        <h3>发放积分</h3>
        <label>积分数<input ref="grantInput" v-model.number="grantAmount" type="number" min="1" max="2147483647"
                          step="1" required :disabled="grantBusy"></label>
        <label>发放理由（选填）<textarea v-model="grantReason" rows="3" maxlength="200" :disabled="grantBusy"></textarea></label>
        <p v-if="grantFailure" role="alert" class="notice notice-error">{{ grantFailure }}</p>
        <p v-if="grantMessage" role="status" class="notice notice-success">{{ grantMessage }}</p>
        <button type="submit" class="primary-button" :disabled="grantBusy">{{ grantBusy ? '发放中…' : '确认发放' }}</button>
      </form>
    </div>
  </dialog>
  <MediaPreview ref="preview" />
</template>

<style scoped>
.points-grant { display: grid; gap: 12px; margin-top: 20px; padding-top: 16px; border-top: 1px solid var(--line); }
.points-grant h3, .points-grant p { margin: 0; }
.points-grant label { display: grid; gap: 6px; }
.points-grant input, .points-grant textarea { font:inherit; padding:8px; border:1px solid var(--control-edge); border-radius:9px; background:var(--control); }
.points-grant textarea { resize: vertical; }
.points-grant button { justify-self: start; }
.detail-media { display:flex; align-items:center; gap:12px; padding:10px; background:var(--canvas); border-radius:10px; margin-bottom:12px; }
.detail-media .table-thumbnail { width:94px; height:56px; }
.prose-field { white-space:pre-wrap; }
</style>
