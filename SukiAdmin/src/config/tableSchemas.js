const define = (fields, keyFields = []) => fields.map(([name, label]) => ({
  name, label, key: keyFields.includes(name), type: 'string',
}))

export const tableSchemas = {
  suki_user: define([['user_id', 'App 用户 ID'], ['username', '登录账号'], ['nickname', '昵称'], ['status', '账号状态'], ['created_at', '创建时间']], ['user_id']),
  suki_couple: define([['couple_id', '情侣空间 ID'], ['time_zone', '日记时区'], ['created_at', '创建时间']], ['couple_id']),
  suki_couple_member: define([['user_id', '成员用户 ID'], ['couple_id', '情侣空间 ID'], ['member_slot', '成员位置']], ['user_id', 'couple_id']),
  suki_couple_invite: define([['issuer_id', '邀请发起用户 ID'], ['expires_at', '到期时间']], ['issuer_id']),
  suki_log_entry: define([['couple_id', '情侣空间 ID'], ['user_id', '日记作者 ID'], ['log_date', '记录日期'], ['mood', '心情'], ['note', '心情文字'], ['media_id', '关联视频 UUID'], ['updated_at', '更新时间']], ['couple_id', 'user_id', 'log_date']),
  suki_media: define([['media_id', '视频 UUID'], ['couple_id', '情侣空间 ID'], ['owner_id', '上传用户 ID'], ['size_bytes', '视频大小（字节）'], ['duration_ms', '时长（毫秒）'], ['status', '上传状态'], ['created_at', '上传时间']], ['media_id']),
  sys_config: define([['config_id', '参数 ID'], ['config_name', '参数名称'], ['config_key', '参数键名'], ['config_value', '参数键值'], ['config_type', '系统内置'], ['remark', '备注']], ['config_id']),
  sys_post: define([['post_id', '岗位 ID'], ['post_code', '岗位编码'], ['post_name', '岗位名称'], ['post_sort', '显示顺序'], ['status', '岗位状态'], ['remark', '备注']], ['post_id']),
  sys_dict_type: define([['dict_id', '字典 ID'], ['dict_name', '字典名称'], ['dict_type', '字典类型'], ['status', '状态'], ['remark', '备注']], ['dict_id']),
  sys_dict_data: define([['dict_code', '字典条目 ID'], ['dict_type', '字典类型'], ['dict_label', '标签'], ['dict_value', '键值'], ['dict_sort', '显示顺序'], ['status', '状态'], ['remark', '备注']], ['dict_code']),
}
