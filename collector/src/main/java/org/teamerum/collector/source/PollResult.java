package org.teamerum.collector.source;

import java.util.List;
import java.util.Map;
import org.teamerum.common.model.AircraftReport;

/**
 * 한 주기(두 원 호출) 결과.
 *
 * @param reports 병합된 보고. 발행 대상
 * @param dropped 제외 사유별 개수(두 원 합계)
 * @param succeeded 해석까지 성공한 원의 수
 * @param failed 호출 실패 또는 해석 실패한 원의 수
 * @param rateLimitWaitMs 429를 받았으면 쉬어야 할 시간(ms), 아니면 0
 */
public record PollResult(
        List<AircraftReport> reports,
        Map<DropReason, Integer> dropped,
        int succeeded,
        int failed,
        long rateLimitWaitMs) {

    public PollResult {
        reports = List.copyOf(reports);
        dropped = Map.copyOf(dropped);
    }

    public boolean rateLimited() {
        return rateLimitWaitMs > 0;
    }
}
