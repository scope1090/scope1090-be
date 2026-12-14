package org.teamerum.collector.kafka;

import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.ProducerFactory;

@SpringBootTest
class KafkaProducerConfigTest {

    @Autowired ProducerFactory<?, ?> producerFactory;

    @Test
    void 설정으로_프로듀서를_만들_수_있다() {
        assertThatCode(() -> producerFactory.createProducer().close()).doesNotThrowAnyException();
    }
}
