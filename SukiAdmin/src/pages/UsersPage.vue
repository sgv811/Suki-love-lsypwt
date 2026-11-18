<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { adminApi } from '../api/admin'
import TableData from '../TableData.vue'
import CustomSelect from '../components/CustomSelect.vue'

const props = defineProps({ csrfToken: String })
const tabs = [['suki_user', 'App 用户'], ['suki_couple', '情侣空间'], ['suki_couple_member', '空间成员'], ['suki_couple_invite', '绑定邀请']]
const current = ref(tabs[0][0])
const rows = ref([]); const total = ref(0); const page = ref(1); const size = ref(20); const query = ref('')
const busy = ref(false); const error = ref(''); const modal = ref(''); const form = ref({}); const saving = ref(false)
const pages = computed(() => Math.max(1, Math.ceil(total.value / size.value)))
const sizeOptions = [10, 20, 50, 100].map(value => ({ value, label: String(value) }))
const statusOptions = [{ value: 1, label: '正常' }, { value: 0, label: '停用' }]
async function load() {
  if (current.value !== 'suki_user') return
  busy.value = true; error.value = ''
  try { const result = await adminApi.getAppUsers({ page: page.value, size: size.value, q: query.value }); rows.value = result.rows; total.value = result.total }
  catch (e) { error.value = e.message } finally { busy.value = false }
}
watch([current, page, size], load); onMounted(load)
function open(action, user = {}) { modal.value = action; form.value = { username: '', nickname: '', password: '', status: 1, ...user } }
async function save() {
  saving.value = true; error.value = ''
  try {
    if (modal.value === 'create') await adminApi.createAppUser(form.value, props.csrfToken)
    else if (modal.value === 'edit') await adminApi.updateAppUser(form.value.userId, form.value, props.csrfToken)
    else if (modal.value === 'reset') await adminApi.resetAppUserPassword(form.value.userId, form.value.password, props.csrfToken)
    else if (modal.value === 'disable') await adminApi.deactivateAppUser(form.value.userId, props.csrfToken)
    modal.value = ''; await load()
  } catch (e) { error.value = e.message } finally { saving.value = false }
}
const createdAt = value => value ? new Date(value).toLocaleString('zh-CN') : '—'
</script>

<template>
  <section class="users-page">
    <div class="tabs" aria-label="用户与情侣数据">
      <button v-for="[table, label] in tabs" :key="table" class="secondary" :aria-pressed="current === table" @click="current = table">{{ label }}</button>
    </div>
    <section v-if="current === 'suki_user'" class="card data-card">
      <div class="section-heading"><div><h2>App 用户</h2></div><div class="actions"><input v-model.trim="query" aria-label="搜索用户名或昵称" placeholder="搜索用户名或昵称" @keyup.enter="page = 1; load()"><button class="secondary" @click="load">刷新</button><button @click="open('create')">＋ 新增用户</button></div></div>
      <p v-if="error" class="failure" role="alert">{{ error }}</p>
      <div class="table-scroll"><table><thead><tr><th>用户 ID</th><th>登录用户名</th><th>昵称</th><th>情侣空间 ID</th><th>状态</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody><tr v-if="busy && !rows.length"><td colspan="7">&nbsp;</td></tr><tr v-for="user in rows" :key="user.userId"><td>{{ user.userId }}</td><td>{{ user.username }}</td><td>{{ user.nickname }}</td><td>{{ user.coupleId ?? '—' }}</td><td>{{ user.status === 1 ? '正常' : '停用' }}</td><td>{{ createdAt(user.createdAt) }}</td><td class="row-actions"><button class="plain" @click="open('edit', user)">编辑</button><button class="plain" @click="open('reset', user)">重置密码</button><button class="plain danger" :disabled="user.status !== 1" @click="open('disable', user)">停用</button></td></tr></tbody>
      </table></div>
      <footer class="pager"><p class="pager-summary">共 {{ total }} 条 · 第 {{ page }} / {{ pages }} 页</p><label class="page-size">每页 <CustomSelect v-model="size" :options="sizeOptions" label="每页显示条数" /> 条</label><button class="secondary" :disabled="page <= 1" @click="page--">上一页</button><button class="secondary" :disabled="page >= pages" @click="page++">下一页</button></footer>
    </section>
    <TableData v-else :key="current" :table="current" :csrf-token="csrfToken" />
    <dialog :open="!!modal" @click.self="modal = ''"><form @submit.prevent="save"><h2>{{ { create: '新增 App 用户', edit: '编辑 App 用户', reset: '重置登录密码', disable: '停用 App 用户' }[modal] }}</h2>
      <p v-if="modal === 'disable'">停用后该用户将不能登录，已有会话会被撤销，历史日记和视频会保留。</p>
      <template v-else-if="modal === 'create' || modal === 'edit'"><label>用户名<input v-model.trim="form.username" required minlength="3" maxlength="32" pattern="[A-Za-z0-9_.-]+"></label><label>昵称<input v-model.trim="form.nickname" required maxlength="64"></label><label v-if="modal === 'create'">初始密码<input v-model="form.password" type="password" required minlength="8" maxlength="128"></label><label v-if="modal === 'edit'">账号状态<CustomSelect v-model="form.status" :options="statusOptions" label="账号状态" /></label></template>
      <label v-else-if="modal === 'reset'">新密码<input v-model="form.password" type="password" required minlength="8" maxlength="128"></label>
      <p v-if="error" class="failure" role="alert">{{ error }}</p><div class="actions"><button type="button" class="secondary" :disabled="saving" @click="modal = ''">取消</button><button :class="{ 'danger-button': modal === 'disable' }" :disabled="saving">{{ saving ? '保存中…' : '确认' }}</button></div>
    </form></dialog>
  </section>
</template>
