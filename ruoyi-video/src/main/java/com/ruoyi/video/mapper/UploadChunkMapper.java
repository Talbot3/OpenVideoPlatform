package com.ruoyi.video.mapper;

import com.ruoyi.video.domain.UploadChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分片上传记录Mapper接口
 *
 * @author ruoyi
 */
@Mapper
public interface UploadChunkMapper {

    /**
     * 根据ID查询
     */
    UploadChunk selectUploadChunkById(Long id);

    /**
     * 根据uploadId查询所有分片
     */
    List<UploadChunk> selectUploadChunksByUploadId(@Param("uploadId") String uploadId);

    /**
     * 根据uploadId和分片索引查询
     */
    UploadChunk selectByUploadIdAndIndex(@Param("uploadId") String uploadId, @Param("chunkIndex") Integer chunkIndex);

    /**
     * 新增分片记录
     */
    int insertUploadChunk(UploadChunk uploadChunk);

    /**
     * 更新分片状态
     */
    int updateUploadChunk(UploadChunk uploadChunk);

    /**
     * 删除分片记录
     */
    int deleteByUploadId(@Param("uploadId") String uploadId);

    /**
     * 统计已上传分片数
     */
    int countUploadedChunks(@Param("uploadId") String uploadId);
}