package org.teamerum.api.port;

import org.teamerum.api.event.EventAnalysis;

public interface EventAnalysisWriter {

    AnalysisSaveResult save(EventAnalysis analysis);
}
