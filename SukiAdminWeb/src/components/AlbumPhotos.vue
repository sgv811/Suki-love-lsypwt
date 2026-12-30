<script setup>
import { onMounted, onUnmounted, ref } from 'vue';
import { api } from '../api.js';
import { previewLinks } from '../media.js';
import MediaThumbnail from './MediaThumbnail.vue';
import RecordsPagination from './RecordsPagination.vue';

const props = defineProps({ albumId: { type: String, required: true } });
defineEmits(['open']);
const rows = ref([]);
const covers = ref({});
const page = ref(1);
const total = ref(0);
const loading = ref(true);
const error = ref('');
const size = 20;
let request;

async function load(nextPage = page.value) {
  request?.abort();
  const current = new AbortController();
  request = current;
  loading.value = true;
  error.value = '';
  try {
    const id = encodeURIComponent(props.albumId);
    const result = await api(`media/albums/${id}/photos?page=${nextPage}&size=${size}`, current.signal);
    if (current.signal.aborted) return;
    rows.value = result.rows;
    page.value = result.page;
    total.value = result.total;
    covers.value = {};
    if (result.rows.length) {
      const refs = result.rows.map(row => ({ type: 'PHOTO', id: row.id }));
      previewLinks(refs, current.signal).then(links => {
        if (!current.signal.aborted) covers.value = links;
      }).catch(() => {});
    }
  } catch (failure) {
    if (!current.signal.aborted) error.value = failure.message || '相册照片暂不可用。';
  } finally {
    if (!current.signal.aborted) loading.value = false;
  }
}

onMounted(() => load());
onUnmounted(() => request?.abort());
</script>

<template>
  <section class="drawer-section" aria-label="相册照片">
    <h3>相册照片</h3>
    <p v-if="error" class="notice notice-error" role="alert">
      {{ error }} <button type="button" class="text-button" @click="load()">重试</button>
    </p>
    <p v-else-if="!rows.length" class="notice" role="status">{{ loading ? '正在加载照片…' : '相册内暂无照片。' }}</p>
    <div v-else class="album-grid" :aria-busy="loading">
      <figure v-for="row in rows" :key="row.id">
        <MediaThumbnail type="PHOTO" :url="covers['PHOTO:' + row.id]?.url" actionable
                        :label="'查看 ' + row.captureDate + ' 的照片原图'"
                        @open="$emit('open', { type: 'PHOTO', id: row.id })" @unavailable="delete covers['PHOTO:' + row.id]" />
        <figcaption>{{ row.captureDate }}</figcaption>
      </figure>
    </div>
    <RecordsPagination v-if="total > size" :page="page" :size="size" :total="total" :loading="loading" :error="!!error"
                       compact @change="load" />
  </section>
</template>

<style scoped>
.album-grid { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:10px; }
figure { margin:0; min-width:0; }
figcaption { color:var(--muted); font-size:11px; margin-top:4px; }
.album-grid .table-thumbnail { width:100%; height:auto; aspect-ratio:4 / 3; }
.drawer-section :deep(.pagination) { padding-inline:0; margin-top:10px; }
</style>
