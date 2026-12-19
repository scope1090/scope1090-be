package org.teamerum.sink;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
        properties = {
            "spring.kafka.listener.auto-startup=false",
            "sink.mysql.partition.enabled=false",
            "sink.mysql.url=jdbc:mysql://localhost:3306/test",
            "sink.mysql.username=test",
            "sink.mysql.password=test"
        })
class SinkApplicationTests {

    @Test
    void contextLoads() {}
}
