package org.teamerum.sink.port;

import java.util.List;
import org.teamerum.common.model.DlqEnvelope;

public interface DlqWriter {

    void write(List<DlqEnvelope> envelopes);
}
