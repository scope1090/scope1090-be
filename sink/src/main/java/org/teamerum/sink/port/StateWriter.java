package org.teamerum.sink.port;

import java.util.List;

/** 항공기별 최신 상태 저장소 (SPEC 9.4.1). */
public interface StateWriter {

    /** 목록 순서대로 반영한다. 같은 입력을 다시 넣어도 결과가 같아야 한다. */
    void write(List<StateChange> changes);
}
