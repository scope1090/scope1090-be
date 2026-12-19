package org.teamerum.sink.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class PartitionManagerIT {

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static PartitionMapper mapper;

    @BeforeAll
    static void connect() throws Exception {
        String url =
                "jdbc:mysql://"
                        + MYSQL.getHost()
                        + ":"
                        + MYSQL.getMappedPort(3306)
                        + "/scope1090_data?connectionTimeZone=UTC";
        DataSource dataSource = new DriverManagerDataSource(url, "root", MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/PartitionMapper.xml"));
        mapper = new SqlSessionTemplate(factory.getObject()).getMapper(PartitionMapper.class);
    }

    private static PartitionManager manager(String instant, SimpleMeterRegistry meters) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        return new PartitionManager(mapper, clock, meters, 7, 30);
    }

    @Test
    void 파티션을_추가하고_오래된_것을_삭제하며_다시_실행해도_같다() {
        jdbc.update(
                "INSERT INTO track_points (icao24, ts_event_ms, ts_ingest_ms, lat, lon, source)"
                        + " VALUES ('71be01', 1797206401000, 1797206401000, 37.5, 126.5, 'adsb_fi')");
        SimpleMeterRegistry meters = new SimpleMeterRegistry();

        manager("2026-12-19T10:00:00Z", meters).maintain();
        assertThat(mapper.partitionNames())
                .contains("p20261213", "p20261221", "p20261222", "p20261226", "pmax")
                .doesNotContain("p20261227");
        assertThat(mapper.partitionNames().getLast()).isEqualTo("pmax");

        List<String> after = mapper.partitionNames();
        manager("2026-12-19T23:59:59Z", meters).maintain();
        assertThat(mapper.partitionNames()).isEqualTo(after);

        manager("2027-01-14T00:05:00Z", meters).maintain();
        assertThat(mapper.partitionNames())
                .doesNotContain("p20261213", "p20261214")
                .contains("p20261215", "p20270121", "pmax")
                .doesNotContain("p20270122");
        assertThat(meters.get("sink.partition.errors").counter().count()).isZero();
    }

    @Test
    void 실패하면_오류_횟수를_세고_예외를_밖으로_던지지_않는다() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        PartitionMapper broken =
                (PartitionMapper)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {PartitionMapper.class},
                                (proxy, method, args) -> {
                                    throw new IllegalStateException("db down");
                                });
        Clock clock = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC);

        new PartitionManager(broken, clock, meters, 7, 30).maintain();

        assertThat(meters.get("sink.partition.errors").counter().count()).isEqualTo(1.0);
    }
}
