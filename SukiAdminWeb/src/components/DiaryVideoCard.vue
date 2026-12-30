<script setup>
import { onBeforeUnmount, ref, watch } from 'vue';
import { releaseVideo } from '../media.js';

defineProps({
  name: { type: String, required: true },
  entry: { type: Object, default: null },
  cover: { type: String, default: '' },
  url: { type: String, default: '' },
  requested: Boolean,
  error: { type: String, default: '' },
  captured: { type: String, default: '' },
  mood: { type: String, default: '' },
});

const emit = defineEmits(['play', 'failed', 'cover-failed']);
const player = ref(null);
watch(player, (video, previous) => {
  releaseVideo(previous);
  video?.play().catch(() => {});
}, { flush: 'post' });
onBeforeUnmount(() => releaseVideo(player.value));
</script>

<template>
  <article class="diary-entry">
    <div class="diary-entry-heading">
      <strong>{{ name }}</strong>
      <span v-if="mood" class="role admin">{{ mood }}</span>
    </div>
    <div class="diary-video-frame">
      <video v-if="url" ref="player" class="diary-player" :src="url" :poster="cover || undefined"
             controls playsinline preload="metadata" @error="emit('failed')"></video>
      <button v-else-if="entry?.videoReady" type="button" class="diary-poster" :disabled="requested"
              :aria-label="'播放 ' + name + ' 的日记视频'" @click="emit('play')">
        <img v-if="cover" :src="cover" alt="" loading="lazy" referrerpolicy="no-referrer"
             @error="emit('cover-failed')">
        <span class="diary-play-label">{{ requested ? '加载中…' : '播放视频' }}</span>
      </button>
      <p v-else class="diary-empty-video">{{ entry ? '视频尚不可用' : '该时段暂无记录' }}</p>
    </div>
    <p v-if="captured" class="diary-message">拍摄于 {{ captured }}</p>
    <p v-if="entry?.note" class="diary-note">{{ entry.note }}</p>
    <p v-if="error" class="diary-video-error" role="alert">{{ error }}</p>
  </article>
</template>
