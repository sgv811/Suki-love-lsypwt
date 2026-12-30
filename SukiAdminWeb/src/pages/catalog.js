export const groups = [
  ['工作台', ['overview']],
  ['账号与关系', ['users', 'couples', 'points']],
  ['内容与存储', ['journals', 'albums', 'media']],
  ['后台管理', ['appUpdates', 'admins', 'sessions']],
  ['运维', ['serverStatus']]
];

const roles = {USER:'普通用户', ADMIN:'管理员'};
const accountStatuses = {ACTIVE:'启用', DISABLED:'停用'};
const coupleStatuses = {BOUND:'已绑定', PENDING:'待绑定'};
const mediaTypes = {PHOTO:'照片', VIDEO:'视频'};
const mediaStatuses = {READY:'可用', PENDING:'待上传', THUMBNAIL:'缩略图待生成', CLEANUP:'待清理'};
const sessionStatuses = {ACTIVE:'有效', REVOKED:'已撤销', EXPIRED:'已过期'};
const pointKinds = {CHECK_IN:'打卡奖励', CHECK_IN_REMOVED:'删除打卡扣回', ADMIN_GRANT:'后台发放'};
const moods = {Love:'心动', Happy:'开心', Sad:'伤心', Calm:'平静', Irritated:'烦躁', Tired:'心累', Angry:'生气', Excited:'兴奋'};

const col = (key, label, type = 'text', values) => ({key,label,type,values});
const filter = (key, label, choices) => ({key,label,choices});
const status = values => col('status','状态','status',values);
const accounts = [
  col('username','账号','account'), col('nickname','昵称'), col('userId','用户 ID','num'),
  col('role','角色','role',roles), status(accountStatuses), col('createdAt','注册时间（UTC）','time')
];
const media = [
  col('fileId','文件 ID','num'), col('type','类型','text',mediaTypes),
  col('uploaderId','上传者 ID','num'), col('sizeBytes','文件大小','bytes'), status(mediaStatuses),
  col('recordedAt','记录时间（UTC）','time')
];

export const pages = {
  overview:{name:'数据概览', description:'查看账号、情侣关系、打卡和媒体处理进度。'},
  serverStatus:{name:'服务器状态', description:'查看 Suki 服务和数据库的运行状态及资源利用率。'},
  appUpdates:{name:'应用更新', description:'上传签名 APK，并管理安卓端可以下载的版本。'},
  users:{ name:'用户', description:'查询账号状态和积分余额，向用户发放积分。',
    search:'搜索账号、昵称或用户 ID', columns:[...accounts, col('points','积分余额','num')],
    filters:[filter('role','全部角色',roles),filter('status','全部状态',accountStatuses)] },
  couples:{ name:'情侣关系', description:'查询情侣空间与成员的绑定状态。',
    search:'搜索空间 ID 或成员 ID',
    columns:[col('coupleId','空间 ID','num'),col('firstMember','成员一','num'),col('secondMember','成员二','num'),
      status(coupleStatuses),col('sharedDays','共同打卡天数','num'),col('createdAt','创建时间（UTC）','time')],
    details:[col('timeZone','归档时区'),col('firstCheckIns','成员一打卡数','num'),col('secondCheckIns','成员二打卡数','num')],
    filters:[filter('status','全部状态',coupleStatuses)] },
  points:{name:'积分流水', description:'查询打卡奖励、删除扣回和管理员发放记录。',
    search:'搜索账号、用户 ID 或流水 ID',
    columns:[col('entryId','流水 ID','num'),col('username','账号','account'),col('userId','用户 ID','num'),
      col('kind','来源','text',pointKinds),col('delta','积分变动','signed'),col('createdAt','入账时间（UTC）','time')],
    details:[col('reason','原因'),col('adminId','发放人 ID','num'),col('checkInKey','打卡来源节点')],
    filters:[filter('kind','全部来源',pointKinds)] },
  journals:{ name:'日记', description:'按情侣空间和日期查看日记及每日视频。', preview:'video',
    search:'搜索作者、空间或媒体 ID',
    columns:[col('logDate','记录日期','num'),col('coupleId','空间 ID','num'),col('userId','作者 ID','num'),
      col('timelineMode','拍摄模式','text',{ HOURLY:'24 小时', PERIODS:'时间段', LEGACY:'原每日记录' }),
      col('slotLabel','节点'),col('capturedAt','拍摄时间（UTC）','time'),
      col('fileId','媒体 ID','num'),col('updatedAt','更新时间（UTC）','time')],
    details:[col('mood','心情','text',moods),col('note','备注')], filters:[] },
  albums:{ name:'相册', description:'查看相册归属、照片和创建时间。', preview:'album',
    search:'搜索相册名称、相册 ID 或空间 ID',
    columns:[col('albumId','相册 ID','num'),col('name','相册名称'),col('coupleId','空间 ID','num'),
      col('photoCount','照片数','num'),col('createdAt','创建时间（UTC）','time')], filters:[] },
  media:{ name:'媒体文件', description:'核对视频、照片及上传处理状态。', preview:'mixed',
    search:'搜索文件、上传者、空间或相册 ID', columns:media,
    details:[col('coupleId','空间 ID','num'),col('albumId','相册 ID','num'),col('durationMs','视频时长','duration')],
    filters:[filter('type','全部类型',mediaTypes),filter('status','全部状态',mediaStatuses)] },
  admins:{ name:'管理员', description:'查看具有后台登录资格的账号。',
    search:'搜索管理员账号、昵称或 ID', columns:accounts, filters:[filter('status','全部状态',accountStatuses)] },
  sessions:{ name:'后台会话', description:'查看管理员的登录会话和最近使用时间。',
    search:'搜索账号或会话 ID',
    columns:[col('sessionId','会话 ID','num'),col('username','账号','account'),col('createdAt','创建时间（UTC）','time'),
      col('lastUsedAt','最近使用（UTC）','time'),status(sessionStatuses)],
    details:[col('expiresAtSeconds','续期到期（UTC）','epochSeconds')],
    filters:[filter('status','全部状态',sessionStatuses)] }
};
