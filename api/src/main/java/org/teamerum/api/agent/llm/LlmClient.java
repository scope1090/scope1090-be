package org.teamerum.api.agent.llm;

public interface LlmClient {

    LlmResponse complete(LlmRequest request);
}
