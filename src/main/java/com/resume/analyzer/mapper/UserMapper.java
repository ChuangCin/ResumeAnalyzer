package com.resume.analyzer.mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.resume.analyzer.entity.User;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface UserMapper extends BaseMapperPlus<User> {

    default User findByUsername(String username) {
        return selectOne(new QueryWrapper<User>().eq("username", username));
    }

    default User findByPhone(String phone) {
        return selectOne(new QueryWrapper<User>().eq("phone", phone));
    }

    default User findByEmail(String email) {
        return selectOne(new QueryWrapper<User>().eq("email", email));
    }

    default List<User> findByRole(String role) {
        return selectList(new QueryWrapper<User>().eq("role", role));
    }
}
