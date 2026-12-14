package org.teamerum.processor;

import org.apache.kafka.streams.Topology;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.config.KafkaStreamsInfrastructureCustomizer;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.teamerum.processor.config.ProcessorProperties;
import org.teamerum.processor.topology.TopologyConfig;

@Configuration
@EnableKafkaStreams
public class StreamsWiringConfig {

    @Bean
    StreamsBuilderFactoryBeanConfigurer topologyConfigurer(
            ProcessorProperties props, TrackProcessorMetrics metrics) {
        return factoryBean ->
                factoryBean.setInfrastructureCustomizer(
                        new KafkaStreamsInfrastructureCustomizer() {
                            @Override
                            public void configureTopology(Topology topology) {
                                TopologyConfig.apply(topology, props, metrics);
                            }
                        });
    }
}
