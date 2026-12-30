<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue';
import { photoLink, releaseVideo, videoLink } from '../media.js';
import UiIcon from './UiIcon.vue';

const dialog = ref(null);
const player = ref(null);
const url = ref('');
const message = ref('');
const failed = ref(false);
const media = ref(null);
const isPhoto = computed(() => media.value?.type === 'PHOTO');
const title = computed(() => isPhoto.value ? '照片原图' : '视频预览');
let request;

function reset() {
  request?.abort();
  request = undefined;
  releaseVideo(player.value);
  url.value = '';
}

async function show(item) {
  reset();
  media.value = item;
  failed.value = false;
  message.value = isPhoto.value ? '正在加载原图…' : '正在获取视频…';
  if (!dialog.value.open) dialog.value.showModal();
  const current = new AbortController();
  request = current;
  try {
    const link = await (isPhoto.value ? photoLink : videoLink)(item.id, current.signal);
    if (current.signal.aborted) return;
    url.value = link.url;
    await nextTick();
    if (!current.signal.aborted) player.value?.play().catch(() => {});
  } catch (error) {
    if (!current.signal.aborted) {
      failed.value = true;
      message.value = error.message || '媒体暂不可用。';
    }
  }
}

function fail() {
  releaseVideo(player.value);
  url.value = '';
  failed.value = true;
  message.value = isPhoto.value ? '原图加载失败。' : '视频加载失败。';
}

onBeforeUnmount(reset);
defineExpose({ show });
</script>

<template>
  <dialog ref="dialog" class="overlay-dialog modal-card media-dialog" aria-labelledby="media-preview-title" @close="reset"
          @click.self="dialog.close()">
    <div class="drawer-title">
      <h2 id="media-preview-title">{{ title }}</h2>
      <form method="dialog"><button type="submit" class="icon-button" aria-label="关闭预览"><UiIcon name="close" /></button></form>
    </div>
    <div class="media-preview-body">
      <img v-if="url && isPhoto" class="original-image" :src="url" alt="照片原图" referrerpolicy="no-referrer" @error="fail">
      <video v-else-if="url" ref="player" class="table-preview-player" :src="url"
             controls playsinline preload="metadata" @error="fail"></video>
      <div v-else class="media-message" role="status">
        <p>{{ message }}</p>
        <button v-if="failed" type="button" class="text-button" @click="show(media)">重试</button>
      </div>
    </div>
    <footer v-if="url" class="modal-footer">
      <a :href="url" target="_blank" rel="noopener noreferrer" class="text-button">{{ isPhoto ? '在新标签页查看原图' : '在新标签页打开视频' }}</a>
    </footer>
  </dialog>
</template>
