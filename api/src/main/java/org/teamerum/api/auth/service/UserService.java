package org.teamerum.api.auth.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public UserService(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    public UserInfo info(long userId) {
        return users.findById(userId)
                .map(u -> new UserInfo(u.id(), u.email(), u.displayName(), u.role()))
                .orElseThrow(InvalidTokenException::new);
    }

    public UserInfo updateDisplayName(long userId, String displayName) {
        String name = DisplayNameRule.normalize(displayName);
        if (!users.updateDisplayName(userId, name)) {
            throw new InvalidTokenException();
        }
        return info(userId);
    }

    public void withdraw(long userId, String password) {
        var user = users.findById(userId).orElseThrow(InvalidTokenException::new);
        if (password == null || !encoder.matches(password, user.passwordHash())) {
            throw new InvalidCredentialsException();
        }
        users.deleteById(userId);
    }
}
