import DashboardPage from '../pages/DashboardPage.vue'
import DiaryCalendarPage from '../pages/DiaryCalendarPage.vue'
import MediaPage from '../pages/MediaPage.vue'
import UsersPage from '../pages/UsersPage.vue'
import SystemPage from '../pages/SystemPage.vue'

export const routes = {
  home: { title: '工作台', description: 'SukiLog 运营概况。', component: DashboardPage, icon: '▦' },
  diary: { title: '日记日历', description: '按情侣空间查看每日心情、文字与视频。', component: DiaryCalendarPage, icon: '♡' },
  media: { title: '视频管理', description: '查看 App 已上传的视频并下载归档。', component: MediaPage, icon: '▣' },
  users: { title: '用户与情侣空间', description: '查看 App 用户、情侣空间、成员和邀请记录。', component: UsersPage, icon: '♧' },
  system: { title: '系统设置', description: '若依后台管理工具入口。', component: SystemPage, icon: '⚙' },
}

export const navigation = Object.entries(routes).map(([id, route]) => ({ id, label: route.title, icon: route.icon }))
