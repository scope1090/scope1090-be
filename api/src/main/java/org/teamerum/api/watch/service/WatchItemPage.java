package org.teamerum.api.watch.service;

import java.util.List;

public record WatchItemPage(int count, List<WatchItem> items) {}
