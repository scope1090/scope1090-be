package org.teamerum.api.port;

import java.util.Optional;
import org.teamerum.common.model.AircraftState;

public interface AircraftReader {

    /**
     * 현재 상태 1건 조회. 저장소 장애는 AircraftStoreUnavailableException, 복원 실패는 CorruptAircraftStateException
     */
    Optional<AircraftState> find(String icao24);
}
