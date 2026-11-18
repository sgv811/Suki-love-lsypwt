<script setup>
import { onMounted, ref } from 'vue'
import { adminApi } from '../api/admin'

const metrics = ref([])
const error = ref('')
onMounted(async () => {
  const tables = [['suki_user', 'App 用户', 'users'], ['suki_couple', '情侣空间', 'users'],
    ['suki_log_entry', '心情日记', 'diary'], ['suki_media', '已上传视频', 'media']]
  const results = await Promise.all(tables.map(async ([table, label, route]) => {
    try { return { label, route, total: (await adminApi.getTable(table, { size: 1 })).total } }
    catch (failure) { error.value = failure.message; return { label, route, total: '—' } }
  }))
  metrics.value = results
})
</script>

<template>
  <section class="dashboard-page">
    <div class="welcome"><div><h2>把每一天的心情好好收藏</h2><p>查看双方日记、情侣空间与视频上传状态。</p>
      <a class="button" href="#diary">打开日记日历 <span aria-hidden="true">→</span></a></div><div class="illustration" aria-hidden="true"><div class="egg"><b>· ·</b><i></i></div><span>♡</span></div>
    </div>
    <p v-if="error" class="failure" role="alert">部分统计暂时无法读取：{{ error }}</p>
    <div class="metric-grid overview">
      <a v-for="item in metrics" :key="item.label" class="metric" :href="'#' + item.route">
        <h3>{{ item.label }}</h3><strong>{{ item.total }}</strong><span>查看记录 →</span>
      </a>
    </div>
  </section>
</template>
