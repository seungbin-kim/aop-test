package org.example.dao;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.example.model.User;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class BadDao {

    private final SqlSessionTemplate sqlSessionTemplate;

    @PostConstruct
    public void init() {
        // Bean 초기화 직후 sqlSessionTemplate 주입 확인용
    }

    public final int insert(User user) {
        return sqlSessionTemplate.insert("BadMapper.insert", user);
    }
}
