package com.suki.server.module.album.event;

/**
 * 请求异步生成相册缩略图。
 */
public record AlbumThumbnailRequested(String photoId)
{
}