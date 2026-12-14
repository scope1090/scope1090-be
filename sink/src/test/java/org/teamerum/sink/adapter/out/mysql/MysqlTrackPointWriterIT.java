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
import org.teamerum.common.model.AircraftReport;
import org.teamerum.common.model.AircraftState;
import org.teamerum.common.model.Phase;
import org.teamerum.common.model.StateFlag;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class MysqlTrackPointWriterIT {

    private static final long TS = 1_797_206_401_000L;

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static MysqlTrackPointWriter writer;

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
        writer = new MysqlTrackPointWriter(mapper(dataSource));
    }

    private static TrackPointMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/TrackPointMapper.xml"));
        return new SqlSessionTemplate(factory.getObject()).getMapper(TrackPointMapper.class);
    }

    @BeforeEach
    void clear() {
        jdbc.execute("TRUNCATE TABLE track_points");
    }

    @Test
    void storesEveryColumn() {
        AircraftReport report =
                report(TS)
                        .callsign("KAL123")
                        .registration("HL1234")
                        .altBaroFt(12000)
                        .altGeomFt(12100)
                        .gsKt(280.5)
                        .trackDeg(91.5)
                        .vrateFpm(-800)
                        .onGround(false)
                        .squawk("7700")
                        .sigType("adsb_icao")
                        .build();
        AircraftState state =
                AircraftState.of(
                                report,
                                TS,
                                Phase.DESCENT,
                                List.of(StateFlag.ALT_SUSPECT, StateFlag.SPEED_SUSPECT))
                        .withLate(true);

        writer.write(List.of(state));

        assertThat(row())
                .containsEntry("icao24", "71be01")
                .containsEntry("ts_event_ms", TS)
                .containsEntry("ts_ingest_ms", TS + 500)
                .containsEntry("lat", 37.5)
                .containsEntry("lon", 126.5)
                .containsEntry("alt_baro_ft", 12000)
                .containsEntry("alt_geom_ft", 12100)
                .containsEntry("gs_kt", 280.5f)
                .containsEntry("track_deg", 91.5f)
                .containsEntry("vrate_fpm", -800)
                .containsEntry("on_ground", false)
                .containsEntry("squawk", "7700")
                .containsEntry("callsign", "KAL123")
                .containsEntry("phase", "DESCENT")
                .containsEntry("flags", "ALT_SUSPECT,SPEED_SUSPECT")
                .containsEntry("source", "adsb_fi")
                .containsEntry("sig_type", "adsb_icao")
                .containsEntry("late", true);
    }

    @Test
    void storesNullForMissingFields() {
        writer.write(List.of(state(TS)));

        Map<String, Object> row = row();
        for (String column :
                List.of(
                        "alt_baro_ft",
                        "alt_geom_ft",
                        "gs_kt",
                        "track_deg",
                        "vrate_fpm",
                        "on_ground",
                        "squawk",
                        "callsign",
                        "flags",
                        "sig_type")) {
            assertThat(row.get(column)).as(column).isNull();
        }
        assertThat(row).containsEntry("late", false);
    }

    @Test
    void keepsRowCountWhenSameBatchIsWrittenTwice() {
        List<AircraftState> batch = List.of(state(TS), state(TS + 1000));

        writer.write(batch);
        writer.write(batch);

        assertThat(count()).isEqualTo(2);
    }

    @Test
    void keepsFirstValueForSamePoint() {
        writer.write(List.of(stateWithCallsign("KAL123")));
        writer.write(List.of(stateWithCallsign("AAR456")));

        assertThat(row()).containsEntry("callsign", "KAL123");
    }

    @Test
    void writesBatchWithFewInsertStatements() {
        List<AircraftState> batch = IntStream.range(0, 5000).mapToObj(i -> state(TS + i)).toList();
        long before = insertStatements();

        writer.write(batch);

        assertThat(insertStatements() - before).isLessThan(10);
        assertThat(count()).isEqualTo(5000);
    }

    @Test
    void ignoresEmptyBatch() {
        writer.write(List.of());

        assertThat(count()).isZero();
    }

    private static AircraftReport.Builder report(long tsEventMs) {
        return AircraftReport.builder()
                .icao24("71be01")
                .lat(37.5)
                .lon(126.5)
                .tsEventMs(tsEventMs)
                .tsIngestMs(tsEventMs + 500)
                .source(AircraftReport.SOURCE_ADSB_FI);
    }

    private static AircraftState state(long tsEventMs) {
        return AircraftState.of(report(tsEventMs).build(), tsEventMs, Phase.UNKNOWN, List.of());
    }

    private static AircraftState stateWithCallsign(String callsign) {
        return AircraftState.of(
                report(TS).callsign(callsign).build(), TS, Phase.UNKNOWN, List.of());
    }

    private static long insertStatements() {
        return jdbc.queryForObject(
                "SHOW GLOBAL STATUS LIKE 'Com_insert'", (rs, rowNum) -> rs.getLong("Value"));
    }

    private static Map<String, Object> row() {
        return jdbc.queryForMap("SELECT * FROM track_points");
    }

    private static int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM track_points", Integer.class);
    }
}
