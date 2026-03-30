package org.example.dao;

import lombok.RequiredArgsConstructor;
import org.example.model.User;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class GoodDao {

    private final SqlSessionTemplate sqlSessionTemplate;

    public int insert(User user) {
        return sqlSessionTemplate.insert("GoodMapper.insert", user);
    }
}
