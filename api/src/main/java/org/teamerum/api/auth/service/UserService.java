package org.teamerum.api.auth.service;

import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    public UserInfo info(long userId) {
        return users.findById(userId)
                .map(u -> new UserInfo(u.id(), u.email(), u.displayName(), u.role()))
                .orElseThrow(InvalidTokenException::new);
    }
}
