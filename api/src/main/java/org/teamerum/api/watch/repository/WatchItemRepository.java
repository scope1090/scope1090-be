package org.teamerum.api.watch.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class WatchItemRepository {

    private final WatchItemMapper mapper;

    public WatchItemRepository(WatchItemMapper mapper) {
        this.mapper = mapper;
    }

    public long insert(long userId, String icao24, String memo, long nowMs) {
        try {
            mapper.insert(userId, icao24, memo, nowMs);
        } catch (DuplicateKeyException e) {
            throw new DuplicateWatchException();
        }
        return mapper.findId(userId, icao24);
    }

    public Optional<WatchItemRow> findById(long id) {
        return Optional.ofNullable(mapper.findById(id));
    }

    public List<WatchItemRow> findPage(Long userId, int limit, int offset) {
        return mapper.findPage(userId, limit, offset);
    }

    public int countByUser(long userId) {
        return mapper.countByUser(userId);
    }

    public boolean updateMemo(long id, String memo, long nowMs) {
        return mapper.updateMemo(id, memo, nowMs) == 1;
    }

    public boolean deleteById(long id) {
        return mapper.deleteById(id) == 1;
    }
}
