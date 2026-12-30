package com.suki.server.module.album.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.suki.server.module.album.entity.SukiAlbumPhoto;

/**
 * 相册照片数据访问，分页、状态机、缩略图租约全部使用 MyBatis-Plus。
 */
public interface SukiAlbumPhotoMapper extends BaseMapper<SukiAlbumPhoto>
{
}