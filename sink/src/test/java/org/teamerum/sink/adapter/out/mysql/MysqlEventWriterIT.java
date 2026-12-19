package org.teamerum.sink.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.teamerum.common.model.AircraftEvent;
import org.teamerum.common.model.EventType;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class MysqlEventWriterIT {

    private static final long TS = 1_797_206_401_000L;

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static MysqlEventWriter writer;

    @BeforeAll
    static void connect() throws Exception {
        String url =
                "jdbc:mysql://"
                        + MYSQL.getHost()
                        + ":"
                        + MYSQL.getMappedPort(3306)
                        + "/scope1090_data?rewriteBatchedStatements=true&connectionTimeZone=UTC";
        DataSource dataSource = new DriverManagerDataSource(url, "root", MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        writer = new MysqlEventWriter(mapper(dataSource));
    }

    private static FlightEventMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/FlightEventMapper.xml"));
        return new SqlSessionTemplate(factory.getObject()).getMapper(FlightEventMapper.class);
    }

    @BeforeEach
    void clear() {
        jdbc.execute("DELETE FROM flight_events");
    }

    @Test
    void 모든_컬럼이_저장된다() {
        writer.write(
                List.of(
                        AircraftEvent.of(
                                EventType.AIRPORT_ENTER,
                                "71be01",
                                "KAL123",
                                TS,
                                37.46,
                                126.44,
                                "RKSI",
                                Map.of("distance_km", 12.4))));

        assertThat(row())
                .containsEntry("event_id", "AIRPORT_ENTER:71be01:" + TS)
                .containsEntry("type", "AIRPORT_ENTER")
                .containsEntry("icao24", "71be01")
                .containsEntry("callsign", "KAL123")
                .containsEntry("ts_event_ms", TS)
                .containsEntry("lat", 37.46)
                .containsEntry("lon", 126.44)
                .containsEntry("airport_icao", "RKSI");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT details->>'$.distance_km' FROM flight_events",
                                String.class))
                .isEqualTo("12.4");
    }

    @Test
    void 없는_값은_null로_저장된다() {
        writer.write(List.of(event(TS)));

        Map<String, Object> row = row();
        for (String column : List.of("callsign", "airport_icao", "details")) {
            assertThat(row.get(column)).as(column).isNull();
        }
    }

    @Test
    void 같은_배치를_두_번_저장해도_행_수가_같다() {
        List<AircraftEvent> batch = List.of(event(TS), event(TS + 1000));

        writer.write(batch);
        writer.write(batch);

        assertThat(count()).isEqualTo(2);
    }

    @Test
    void 같은_이벤트를_다시_저장하면_처음_값이_남는다() {
        writer.write(List.of(withCallsign("KAL123")));
        writer.write(List.of(withCallsign("AAR456")));

        assertThat(row()).containsEntry("callsign", "KAL123");
    }

    @Test
    void 대량_배치는_적은_INSERT_문으로_저장한다() {
        List<AircraftEvent> batch = IntStream.range(0, 2000).mapToObj(i -> event(TS + i)).toList();
        long before = insertStatements();

        writer.write(batch);

        assertThat(insertStatements() - before).isLessThan(10);
        assertThat(count()).isEqualTo(2000);
    }

    @Test
    void 빈_배치는_저장하지_않는다() {
        writer.write(List.of());

        assertThat(count()).isZero();
    }

    private static AircraftEvent event(long tsEventMs) {
        return AircraftEvent.of(
                EventType.SIGNAL_LOST, "71be01", null, tsEventMs, 37.5, 126.5, null, null);
    }

    private static AircraftEvent withCallsign(String callsign) {
        return AircraftEvent.of(EventType.LANDING, "71be01", callsign, TS, 37.5, 126.5, null, null);
    }

    private static long insertStatements() {
        return jdbc.queryForObject(
                "SHOW GLOBAL STATUS LIKE 'Com_insert'", (rs, rowNum) -> rs.getLong("Value"));
    }

    private static Map<String, Object> row() {
        return jdbc.queryForMap("SELECT * FROM flight_events");
    }

    private static int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM flight_events", Integer.class);
    }
}
