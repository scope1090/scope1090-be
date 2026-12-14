package org.teamerum.processor.domain;

import org.teamerum.common.model.DlqReason;

public record Rejection(DlqReason reason, String detail) {}
