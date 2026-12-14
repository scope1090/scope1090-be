package org.teamerum.processor.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProcessorPropertiesBindingTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withUserConfiguration(ProcessorConfig.class);

    @Test
    void application_yml의_값이_명세_기본값으로_읽힌다() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            ProcessorProperties p = context.getBean(ProcessorProperties.class);

            assertThat(p.validation().maxImpliedSpeedKt()).isEqualTo(1800.0);
            assertThat(p.validation().consecutiveTeleportLimit()).isEqualTo(3);
            assertThat(p.validation().altMinFt()).isEqualTo(-1500);
            assertThat(p.validation().altMaxFt()).isEqualTo(60000);
            assertThat(p.validation().speedMaxKt()).isEqualTo(1500.0);
            assertThat(p.validation().futureSkewMs()).isEqualTo(5000L);
            assertThat(p.lateness().maxMs()).isEqualTo(600_000L);
            assertThat(p.stale().signalLostMs()).isEqualTo(300_000L);
            assertThat(p.stale().tombstoneMs()).isEqualTo(600_000L);
            assertThat(p.ctx().retentionMs()).isEqualTo(1_800_000L);
            assertThat(p.ctx().callsignCarryMs()).isEqualTo(600_000L);
            assertThat(p.punctuate().intervalMs()).isEqualTo(30_000L);
            assertThat(p.geofence().enterKm()).isEqualTo(15.0);
            assertThat(p.geofence().exitKm()).isEqualTo(20.0);
            assertThat(p.geofence().altMaxFt()).isEqualTo(10000);
            assertThat(p.takeoffAirportMatchKm()).isEqualTo(10.0);
            assertThat(p.landingAirportMatchKm()).isEqualTo(10.0);
            assertThat(p.phase().climbFpm()).isEqualTo(500);
            assertThat(p.phase().descentFpm()).isEqualTo(-500);
            assertThat(p.phase().cruiseAltFt()).isEqualTo(18000);
            assertThat(p.event().rapidDescentFpm()).isEqualTo(-6000);
            // 예약어 static은 @Name("static")으로 바인딩한다
            assertThat(p.staticData().airportsCsv()).isEqualTo("../infra/data/airports.csv");
        });
    }

    @Test
    void 속성으로_값을_덮어쓸_수_있다() {
        runner.withPropertyValues("processor.ctx.callsign-carry-ms=120000")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ProcessorProperties.class).ctx().callsignCarryMs())
                            .isEqualTo(120_000L);
                });
    }

    @Test
    void 관계가_어긋난_값이면_기동이_실패한다() {
        runner.withPropertyValues("processor.stale.tombstone-ms=1800000")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalArgumentException.class);
                });
    }

    @Test
    void 필수_키가_빠지면_기동이_실패한다() {
        new ApplicationContextRunner()
                .withUserConfiguration(ProcessorConfig.class)
                .run(context -> assertThat(context).hasFailed());
    }
}
