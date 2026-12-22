package org.teamerum.api.watch.service;

import java.time.Clock;
import org.springframework.stereotype.Service;
import org.teamerum.api.auth.repository.UserRepository;
import org.teamerum.api.auth.service.InvalidRequestException;
import org.teamerum.api.auth.service.InvalidTokenException;
import org.teamerum.api.watch.repository.DuplicateWatchException;
import org.teamerum.api.watch.repository.WatchItemRepository;
import org.teamerum.api.watch.repository.WatchItemRow;
import org.teamerum.common.model.Icao24;

@Service
public class WatchItemService {

    static final int MAX_MEMO_LENGTH = 500;
    static final int MAX_ITEMS_PER_USER = 100;
    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    private final WatchItemRepository items;
    private final UserRepository users;
    private final Clock clock;

    public WatchItemService(WatchItemRepository items, UserRepository users, Clock clock) {
        this.items = items;
        this.users = users;
        this.clock = clock;
    }

    public WatchItem add(long userId, String icao24, String memo) {
        requireUser(userId);
        String normalizedIcao = normalizeIcao24(icao24);
        String normalizedMemo = normalizeMemo(memo);
        if (items.countByUser(userId) >= MAX_ITEMS_PER_USER) {
            throw new WatchLimitExceededException();
        }
        long id;
        try {
            id = items.insert(userId, normalizedIcao, normalizedMemo, clock.millis());
        } catch (DuplicateWatchException e) {
            throw new AlreadyWatchedException();
        }
        return get(userId, id);
    }

    public WatchItemPage list(long userId, boolean mineOnly, Integer limit, Integer offset) {
        requireUser(userId);
        int effectiveLimit = limit == null ? DEFAULT_LIMIT : limit;
        int effectiveOffset = offset == null ? 0 : offset;
        if (effectiveLimit < 1 || effectiveLimit > MAX_LIMIT) {
            throw new InvalidRequestException("limit", "limit must be between 1 and " + MAX_LIMIT);
        }
        if (effectiveOffset < 0) {
            throw new InvalidRequestException("offset", "offset must be 0 or greater");
        }
        var rows =
                items.findPage(mineOnly ? userId : null, effectiveLimit, effectiveOffset).stream()
                        .map(row -> toItem(row, userId))
                        .toList();
        return new WatchItemPage(rows.size(), rows);
    }

    public WatchItem get(long userId, long id) {
        requireUser(userId);
        return toItem(find(id), userId);
    }

    public WatchItem updateMemo(long userId, long id, String memo) {
        requireUser(userId);
        String normalizedMemo = normalizeMemo(memo);
        requireAuthor(find(id), userId);
        if (!items.updateMemo(id, normalizedMemo, clock.millis())) {
            throw new WatchItemNotFoundException();
        }
        return get(userId, id);
    }

    public void delete(long userId, long id) {
        requireUser(userId);
        requireAuthor(find(id), userId);
        if (!items.deleteById(id)) {
            throw new WatchItemNotFoundException();
        }
    }

    private void requireUser(long userId) {
        if (users.findById(userId).isEmpty()) {
            throw new InvalidTokenException();
        }
    }

    private WatchItemRow find(long id) {
        return items.findById(id).orElseThrow(WatchItemNotFoundException::new);
    }

    private static void requireAuthor(WatchItemRow row, long userId) {
        if (row.userId() != userId) {
            throw new WatchItemForbiddenException();
        }
    }

    private static WatchItem toItem(WatchItemRow row, long viewerId) {
        boolean mine = row.userId() == viewerId;
        return new WatchItem(
                row.id(),
                row.icao24(),
                mine ? row.memo() : null,
                row.createdMs(),
                row.updatedMs(),
                new WatchItem.Author(row.userId(), row.authorName()),
                mine);
    }

    private static String normalizeIcao24(String icao24) {
        if (icao24 == null) {
            throw new InvalidRequestException("icao24", "icao24 is required");
        }
        try {
            return Icao24.of(icao24).value();
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("icao24", "icao24 must be 6 hex characters");
        }
    }

    private static String normalizeMemo(String memo) {
        if (memo == null) {
            return null;
        }
        String stripped = memo.strip();
        if (stripped.isEmpty()) {
            return null;
        }
        if (stripped.codePointCount(0, stripped.length()) > MAX_MEMO_LENGTH) {
            throw new InvalidRequestException(
                    "memo", "memo must be at most " + MAX_MEMO_LENGTH + " characters");
        }
        return stripped;
    }
}
