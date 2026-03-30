package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.dao.BadDao;
import org.example.dao.GoodDao;
import org.example.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private final GoodDao goodDao;
    private final BadDao badDao;

    @Transactional
    public void insertViaGoodDao(User user) {
        goodDao.insert(user);
    }

    @Transactional
    public void insertViaBadDao(User user) {
        goodDao.insert(user);
        badDao.insert(user);
    }
}
