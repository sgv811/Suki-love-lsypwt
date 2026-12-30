<script setup>
import UiIcon from './UiIcon.vue';

defineProps({ url: String, type: String, actionable: Boolean, label: String });
defineEmits(['open', 'unavailable']);
</script>

<template>
  <component :is="actionable ? 'button' : 'span'" :type="actionable ? 'button' : undefined"
             :aria-label="actionable ? label : undefined" class="table-thumbnail" :class="{ 'has-cover': url }"
             @click="actionable && $emit('open')">
    <img v-if="url" :src="url" alt="" loading="lazy" decoding="async" referrerpolicy="no-referrer"
         @error="$emit('unavailable')">
    <span class="thumbnail-caption">
      <UiIcon :name="actionable && type === 'VIDEO' ? 'play' : type === 'PHOTO' ? 'albums' : 'media'" />
      <span v-if="!url">{{ actionable ? (type === 'VIDEO' ? '播放' : '看原图') : '暂无' }}</span>
    </span>
  </component>
</template>
