package org.teamerum.api.port;

import java.util.List;
import java.util.Optional;
import org.teamerum.common.geo.Bbox;
import org.teamerum.common.model.AircraftState;

public interface AircraftReader {

    Optional<AircraftState> find(String icao24);

    /**
     * bbox를 덮는 영역의 현재 상태 목록. 정확한 bbox 필터는 호출 측 담당. 복원 실패 항목은 제외하고, 전부 실패하면
     * CorruptAircraftStateException
     */
    List<AircraftState> findIn(Bbox bbox);
}
