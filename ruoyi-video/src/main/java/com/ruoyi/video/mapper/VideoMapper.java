package com.ruoyi.video.mapper;

import com.ruoyi.video.domain.Video;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 视频Mapper接口
 *
 * @author ruoyi
 */
@Mapper
public interface VideoMapper {

    /**
     * 查询视频
     */
    Video selectVideoById(Long id);

    /**
     * 查询视频列表
     */
    List<Video> selectVideoList(Video video);

    /**
     * 查询用户的视频列表
     */
    List<Video> selectVideoListByUserId(@Param("userId") Long userId);

    /**
     * 新增视频
     */
    int insertVideo(Video video);

    /**
     * 修改视频
     */
    int updateVideo(Video video);

    /**
     * 删除视频(软删除)
     */
    int deleteVideoById(Long id);

    /**
     * 批量删除视频
     */
    int deleteVideoByIds(Long[] ids);

    /**
     * 统计用户的视频总大小
     */
    Long sumFileSizeByUserId(@Param("userId") Long userId);

    /**
     * 根据MD5查找已完成的视频
     */
    Video selectByFileMd5(@Param("fileMd5") String fileMd5);

    /**
     * 查找用户未完成的相同MD5上传
     */
    Video selectUploadingByFileMd5(@Param("fileMd5") String fileMd5, @Param("userId") Long userId);
}