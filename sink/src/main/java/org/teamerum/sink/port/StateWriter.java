package org.teamerum.sink.port;

import java.util.List;

public interface StateWriter {

    /** 목록 순서대로 반영. state가 null이면 삭제 */
    void write(List<StateChange> changes);
}
