package org.teamerum.processor;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.StreamsBuilderFactoryBean;

@SpringBootTest(properties = "spring.kafka.streams.auto-startup=false")
class ProcessorApplicationTests {

    @Test
    void contextLoads() {}

    @Autowired KafkaProperties kafkaProperties;
    @Autowired StreamsBuilderFactoryBean streamsFactory;

    @Test
    void streamsPropertiesBound() {
        assertThat(kafkaProperties.getStreams().getApplicationId()).isEqualTo("track-processor");
        assertThat(kafkaProperties.getStreams().getProperties())
                .containsEntry("num.stream.threads", "2")
                .containsEntry(
                        "default.timestamp.extractor",
                        "org.teamerum.processor.topology.IngestTimestampExtractor");
        assertThat(streamsFactory.isAutoStartup()).isFalse();
    }
}
