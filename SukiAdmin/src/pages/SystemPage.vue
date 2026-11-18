<script setup>
const links = [
  ['管理账号', '/system/user'], ['角色权限', '/system/role'], ['后台菜单', '/system/menu'],
  ['组织部门', '/system/dept'], ['岗位设置', '/system/post'], ['数据字典', '/system/dict'],
  ['系统参数', '/system/config'], ['在线会话', '/monitor/online'], ['登录日志', '/monitor/logininfor'],
  ['操作日志', '/monitor/operlog'], ['个人资料', '/system/user/profile'],
]
</script>
<template><section class="system-page"><div class="system-links">
  <a v-for="[label, url] in links" :key="url" class="card tool-link" :href="url" target="_blank" rel="noopener">{{ label }}<span aria-label="在新标签页打开">↗</span></a>
</div></section></template>
