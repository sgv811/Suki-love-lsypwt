<script setup>
import { computed, nextTick, ref } from 'vue'
import { adminApi } from './api/admin'
import { systemApi } from './api/system'
import { usePagedTable } from './composables/usePagedTable'
import { tableSchemas } from './config/tableSchemas'
import CustomSelect from './components/CustomSelect.vue'

const props = defineProps({ table: String, csrfToken: String })
const { data, page, pageSize: size, pageCount: pages, loading, error, load, setPageSize } = usePagedTable(props.table)
const saving = ref(false)
const missingThumbnails = ref({})
const editor = ref(null)
const dialog = ref(null)
const form = ref({})
const moods = { Love: '心动', Happy: '开心', Sad: '伤心', Calm: '平静', Irritated: '烦躁', Tired: '心累', Angry: '生气', Excited: '兴奋' }
const states = { 0: '正常', 1: '停用' }
const editors = {
  suki_couple: [['time_zone', '日记时区', 'text']],
  suki_couple_member: [['couple_id', '情侣空间 ID', 'number'], ['user_id', 'App 用户 ID', 'number'], ['member_slot', '成员位置（1 或 2）', 'number']],
  suki_couple_invite: [['issuer_id', '邀请发起用户 ID', 'number']],
  suki_media: [['status', '视频状态（0归档 1可用）', 'select', { 0: '归档', 1: '可用' }]],
  suki_log_entry: [
    ['couple_id', '情侣空间 ID', 'number'],
    ['user_id', '用户 ID', 'number'],
    ['log_date', '记录日期', 'date'],
    ['mood', '心情', 'select', moods],
    ['media_id', '已上传视频 UUID', 'text'],
    ['note', '心情文字', 'textarea'],
  ],
  sys_config: [
    ['config_name', '参数名称', 'text'], ['config_key', '参数键名', 'text'],
    ['config_value', '参数键值', 'text'], ['config_type', '系统内置', 'select', { N: '否', Y: '是' }],
    ['remark', '备注', 'textarea'],
  ],
  sys_post: [
    ['post_code', '岗位编码', 'text'], ['post_name', '岗位名称', 'text'],
    ['post_sort', '显示顺序', 'number'], ['status', '岗位状态', 'select', states],
    ['remark', '备注', 'textarea'],
  ],
  sys_dict_type: [
    ['dict_name', '字典名称', 'text'], ['dict_type', '字典类型', 'text'],
    ['status', '状态', 'select', states], ['remark', '备注', 'textarea'],
  ],
  sys_dict_data: [
    ['dict_type', '字典类型', 'text'], ['dict_label', '标签', 'text'],
    ['dict_value', '键值', 'text'], ['dict_sort', '显示顺序', 'number'],
    ['css_class', '样式属性', 'text', null, true], ['list_class', '回显样式', 'text', null, true],
    ['is_default', '默认值', 'select', { N: '否', Y: '是' }], ['status', '状态', 'select', states],
    ['remark', '备注', 'textarea'],
  ],
}
const legacy = {
  sys_config: ['config', 'config_id'], sys_post: ['post', 'post_id'],
  sys_dict_type: ['dict', 'dict_id'], sys_dict_data: ['dict/data', 'dict_code'],
}
const fields = computed(() => editors[props.table] || [])
const videos = computed(() => props.table === 'suki_media')
const columns = computed(() => data.value?.columns?.length ? data.value.columns : tableSchemas[props.table] || [])
const camel = key => key.replace(/_([a-z])/g, (_, letter) => letter.toUpperCase())
const labels = {
  suki_log_entry: '心情日记', suki_media: '视频记录', suki_user: 'App 用户', suki_couple: '情侣空间',
  suki_couple_member: '空间成员', suki_couple_invite: '绑定邀请',
}
const columnLabels = {
  suki_media: {
    media_id: '视频 UUID', couple_id: '情侣空间 ID', owner_id: '上传用户 ID', size_bytes: '视频大小（字节）',
    duration_ms: '视频时长（毫秒）', status: '上传状态（0待完成 1已完成）', created_at: '上传时间（北京时间）',
  },
  suki_user: { user_id: 'App 用户 ID', username: '小写登录账号', nickname: 'App 内显示昵称', status: '账号状态', created_at: '账号创建时间' },
  suki_couple: { couple_id: '情侣空间 ID', time_zone: '日记时区', created_at: '空间创建时间' },
  suki_couple_member: { user_id: '成员用户 ID', couple_id: '情侣空间 ID', member_slot: '成员位置（1邀请方 2接受方）' },
  suki_couple_invite: { issuer_id: '邀请发起用户 ID', expires_at: '邀请码到期时间' },
  suki_log_entry: { couple_id: '情侣空间 ID', user_id: '日记作者 ID', log_date: '记录日期', mood: '心情', note: '心情文字', media_id: '关联视频 UUID', updated_at: '更新时间' },
}
const pageSizeOptions = [10, 20, 50, 100].map(value => ({ value, label: String(value) }))
const selectOptions = choices => Object.entries(choices || {}).map(([value, label]) => ({ value, label }))
function displayValue(row, column) {
  const value = row[column.name]
  if (value == null) return '—'
  if (props.table !== 'suki_media' || column.name !== 'created_at') return value

  const timestamp = String(value)
  const utcDate = new Date(/[zZ]|[+-]\d{2}:?\d{2}$/.test(timestamp)
    ? timestamp
    : `${timestamp.replace(' ', 'T')}Z`)
  if (Number.isNaN(utcDate.getTime())) return value
  return new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  }).format(utcDate)
}

async function open(action, row = {}) {
  editor.value = action
  form.value = { ...row }
  for (const [key, , type, choices] of fields.value) {
    form.value[key] ??= type === 'select' ? Object.keys(choices)[0] : ''
  }
  await nextTick()
  dialog.value.showModal()
}

async function save() {
  if (saving.value) return
  saving.value = true
  error.value = ''
  try {
    const row = form.value
    const values = Object.fromEntries(fields.value.map(([key]) => [camel(key), row[key]]))
    if (props.table === 'suki_log_entry') {
      if (editor.value === 'add') await adminApi.createDiary(values, props.csrfToken)
      else if (editor.value === 'edit') await adminApi.updateDiary(values, props.csrfToken)
      else await adminApi.deleteDiary({ coupleId: row.couple_id, userId: row.user_id, logDate: row.log_date }, props.csrfToken)
    } else if (props.table.startsWith('suki_')) {
      const kind = ({ suki_couple: 'couples', suki_couple_member: 'members', suki_couple_invite: 'invites', suki_media: 'media' })[props.table]
      const payload = Object.fromEntries(fields.value.map(([key, , type]) => [camel(key), type === 'number' ? Number(row[key]) : row[key]]))
      if (props.table === 'suki_couple') {
        if (editor.value === 'add') await adminApi.createSukiRow(kind, payload, props.csrfToken)
        else if (editor.value === 'edit') await adminApi.updateSukiRow(kind, row.couple_id, payload, props.csrfToken)
        else await adminApi.deleteSukiRow(`${kind}/${row.couple_id}`, props.csrfToken)
      } else if (props.table === 'suki_couple_member') {
        if (editor.value === 'add') await adminApi.createSukiRow(kind, payload, props.csrfToken)
        else if (editor.value === 'edit') await adminApi.updateSukiRow(kind, row.user_id, payload, props.csrfToken)
        else await adminApi.deleteSukiRow(`${kind}/${row.user_id}/${row.couple_id}`, props.csrfToken)
      } else if (props.table === 'suki_couple_invite') {
        if (editor.value === 'add') {
          const result = await adminApi.createSukiRow(kind, { userId: payload.issuerId }, props.csrfToken)
          window.alert(`一次性邀请码：${result.code}\n有效期：10 分钟`)
        } else await adminApi.deleteSukiRow(`${kind}/${row.issuer_id}`, props.csrfToken)
      } else {
        await adminApi.updateSukiRow(kind, `${row.media_id}/archive`, payload, props.csrfToken)
      }
    } else {
      const [endpoint, id] = legacy[props.table]
      const body = new URLSearchParams(editor.value === 'remove' ? { ids: row[id] } : values)
      if (editor.value === 'edit') body.set(camel(id), row[id])
      await systemApi.mutateLegacyResource('/system/' + endpoint + '/' + editor.value, 'POST', body, props.csrfToken)
    }
    dialog.value.close()
    await load()
  } catch (failure) {
    error.value = failure.message
  } finally {
    saving.value = false
  }
}
</script>

<template>
    <section class="card data-card">
    <div class="section-heading">
      <div><h2>{{ labels[table] || table }}</h2></div>
      <div class="actions">
        <button class="secondary" :disabled="loading" @click="load">刷新</button>
        <button v-if="fields.length && table !== 'suki_media'" :disabled="loading || !!error" @click="open('add')">＋ 新增记录</button>
      </div>
    </div>
    <p v-if="error" class="failure" role="alert">{{ error }}</p>
    <div class="table-scroll">
        <table>
          <thead><tr>
            <th v-if="videos" class="thumbnail-column">视频缩略图</th>
            <th v-for="column in columns" :key="column.name" :title="column.label">
              {{ columnLabels[table]?.[column.name] || column.label || column.name }} <small>{{ column.name }}</small>
            </th>
            <th v-if="fields.length || videos" class="row-actions">操作</th>
          </tr></thead>
          <tbody>
            <template v-if="!data">
              <tr v-for="skeleton in 4" :key="'skeleton-' + skeleton" class="skeleton-row" aria-hidden="true">
                <td v-if="videos"><span class="skeleton-block thumbnail-skeleton"></span></td>
                <td v-for="column in columns" :key="column.name"><span class="skeleton-block"></span></td>
                <td v-if="fields.length || videos"><span class="skeleton-block"></span></td>
              </tr>
            </template>
            <tr v-else v-for="(row, index) in data.rows" :key="index">
              <td v-if="videos" class="thumbnail-cell">
                <img v-if="!missingThumbnails[row.media_id]" :src="'/api/admin/diary/media/' + row.media_id + '/thumbnail'"
                  :alt="'视频 ' + row.media_id + ' 的首帧缩略图'" loading="lazy" @error="missingThumbnails[row.media_id] = true">
                <span v-else class="thumbnail-placeholder" aria-label="尚无缩略图">暂无封面</span>
              </td>
              <td v-for="column in data.columns" :key="column.name">
                {{ column.name === 'mood' ? moods[row[column.name]] || row[column.name] : displayValue(row, column) }}
              </td>
              <td v-if="fields.length" class="row-actions">
                <button v-if="table !== 'suki_couple_invite'" class="plain" @click="open('edit', row)">编辑</button>
                <button v-if="table !== 'suki_media'" class="plain danger" @click="open('remove', row)">删除</button>
                <a v-if="videos && Number(row.status) === 1" class="button secondary" :href="'/api/admin/videos/' + row.media_id" target="_blank" rel="noopener">下载 MP4</a>
              </td>
              <td v-else-if="videos" class="row-actions">
                <a v-if="Number(row.status) === 1" class="button secondary" :href="'/api/admin/videos/' + row.media_id"
                  target="_blank" rel="noopener">下载 MP4</a>
                <span v-else>等待上传</span>
              </td>
            </tr>
          </tbody>
        </table>
    </div>
      <p v-if="data && !data.rows.length" class="empty">暂无记录</p>
      <footer class="pager">
        <p v-if="data" class="pager-summary">共 {{ data.total.toLocaleString('zh-CN') }} 条 · 第 {{ page }} / {{ pages }} 页</p>
        <label class="page-size">每页
          <CustomSelect :model-value="size" :options="pageSizeOptions" label="每页显示条数" @update:model-value="setPageSize" />
          条
        </label>
        <button class="secondary" :disabled="page === 1 || loading" @click="page--">上一页</button>
        <button class="secondary" :disabled="page >= pages || loading" @click="page++">下一页</button>
      </footer>
  </section>
  <dialog ref="dialog" @cancel="saving && $event.preventDefault()">
    <form @submit.prevent="save">
      <h2>{{ { add: '新增记录', edit: '编辑记录', remove: '删除记录' }[editor] }}</h2>
      <p v-if="editor === 'remove'">删除后无法恢复。确定删除这条记录吗？</p>
      <template v-else>
        <label v-for="[key, label, type, choices, optional] in fields" :key="key">
          {{ label }}
          <CustomSelect v-if="type === 'select'" v-model="form[key]" :options="selectOptions(choices)" :label="label" />
          <textarea v-else-if="type === 'textarea'" v-model="form[key]" rows="3" maxlength="500"></textarea>
          <input v-else v-model="form[key]" :type="type === 'number' ? 'text' : type"
            :inputmode="type === 'number' ? 'numeric' : undefined" :pattern="type === 'number' ? '[0-9]+' : undefined"
            :readonly="editor === 'edit' && data?.columns.some(column => column.name === key && column.key)" :required="!optional">
        </label>
      </template>
      <p v-if="error" class="failure" role="alert">{{ error }}</p>
      <div class="actions">
        <button type="button" class="secondary" :disabled="saving" @click="dialog.close()">取消</button>
        <button :class="{ 'danger-button': editor === 'remove' }" :disabled="saving">{{ saving ? '提交中…' : '确认' }}</button>
      </div>
    </form>
  </dialog>
</template>
