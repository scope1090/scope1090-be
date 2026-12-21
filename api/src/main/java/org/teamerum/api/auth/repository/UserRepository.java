package org.teamerum.api.auth.repository;

import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final UserMapper mapper;

    public UserRepository(UserMapper mapper) {
        this.mapper = mapper;
    }

    public UserRow insert(
            String email, String passwordHash, String displayName, String role, long createdMs) {
        try {
            mapper.insert(email, passwordHash, displayName, role, createdMs);
        } catch (DuplicateKeyException e) {
            throw new DuplicateEmailException();
        }
        return mapper.findByEmail(email);
    }

    public Optional<UserRow> findByEmail(String email) {
        return Optional.ofNullable(mapper.findByEmail(email));
    }

    public Optional<UserRow> findById(long id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    public boolean updateDisplayName(long id, String displayName) {
        return mapper.updateDisplayName(id, displayName) == 1;
    }

    public boolean deleteById(long id) {
        return mapper.deleteById(id) == 1;
    }
}
