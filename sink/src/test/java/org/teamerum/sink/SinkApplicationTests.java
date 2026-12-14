package org.teamerum.sink;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class SinkApplicationTests {

    @Test
    void contextLoads() {}
}
