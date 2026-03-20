package com.ruoyi.video.mapper;

import com.ruoyi.video.domain.UserStorage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 用户存储配额Mapper接口
 *
 * @author ruoyi
 */
@Mapper
public interface UserStorageMapper {

    /**
     * 根据用户ID查询
     */
    UserStorage selectByUserId(@Param("userId") Long userId);

    /**
     * 查询所有用户存储信息
     */
    List<UserStorage> selectUserStorageList(UserStorage userStorage);

    /**
     * 新增用户存储记录
     */
    int insertUserStorage(UserStorage userStorage);

    /**
     * 更新用户存储信息
     */
    int updateUserStorage(UserStorage userStorage);

    /**
     * 增加用户已使用存储量
     */
    int incrementUsedStorage(@Param("userId") Long userId, @Param("bytes") Long bytes);

    /**
     * 减少用户已使用存储量
     */
    int decrementUsedStorage(@Param("userId") Long userId, @Param("bytes") Long bytes);
}