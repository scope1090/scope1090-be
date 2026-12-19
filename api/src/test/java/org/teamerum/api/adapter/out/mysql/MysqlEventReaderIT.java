package org.teamerum.api.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.port.EventStoreUnavailableException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class MysqlEventReaderIT {

    private static final long DAY = 1_797_206_400_000L;

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static MysqlEventReader reader;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource("scope1090_data");
        jdbc = new JdbcTemplate(dataSource);
        reader = new MysqlEventReader(mapper(dataSource));
    }

    private static DataSource dataSource(String database) {
        String url =
                "jdbc:mysql://"
                        + MYSQL.getHost()
                        + ":"
                        + MYSQL.getMappedPort(3306)
                        + "/"
                        + database
                        + "?connectionTimeZone=UTC&connectTimeout=2000";
        return new DriverManagerDataSource(url, "root", MYSQL.getPassword());
    }

    private static FlightEventMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/FlightEventMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(FlightEventMapper.class);
    }

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM flight_events");
        insert("TAKEOFF", "71be01", "KAL123", DAY + 1_000, "RKSI", "{\"airport_match_km\": 3.2}");
        insert("LANDING", "71be01", "KAL123", DAY + 5_000, "RKSI", "{\"airport_match_km\": 1.1}");
        insert("EMERGENCY_SQUAWK", "71be02", null, DAY + 3_000, null, "{\"squawk\": \"7700\"}");
        insert("TAKEOFF", "71be03", "AAR456", DAY + 4_000, "RKPC", null);
        insert("SIGNAL_LOST", "71be02", null, DAY + 2_000, null, null);
    }

    private static void insert(
            String type, String icao24, String callsign, long ts, String airport, String details) {
        jdbc.update(
                "INSERT INTO flight_events (event_id, type, icao24, callsign, ts_event_ms, lat,"
                        + " lon, airport_icao, details) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                type + ":" + icao24 + ":" + ts,
                type,
                icao24,
                callsign,
                ts,
                airport == null ? null : 37.5,
                airport == null ? null : 126.5,
                airport,
                details);
    }

    private static EventQuery query(
            String type, String icao24, String airport, Long from, Long to, int limit) {
        return new EventQuery(type, icao24, airport, from, to, limit);
    }

    @Test
    void 조건이_없으면_최신순으로_모두_돌려준다() {
        assertThat(reader.find(query(null, null, null, null, null, 100)))
                .extracting(EventView::tsEventMs)
                .containsExactly(DAY + 5_000, DAY + 4_000, DAY + 3_000, DAY + 2_000, DAY + 1_000);
    }

    @Test
    void 모든_컬럼과_details를_돌려주고_없는_값은_null이다() {
        List<EventView> events = reader.find(query("TAKEOFF", "71be01", null, null, null, 10));

        assertThat(events).hasSize(1);
        EventView event = events.getFirst();
        assertThat(event.eventId()).isEqualTo("TAKEOFF:71be01:" + (DAY + 1_000));
        assertThat(event.type()).isEqualTo("TAKEOFF");
        assertThat(event.icao24()).isEqualTo("71be01");
        assertThat(event.callsign()).isEqualTo("KAL123");
        assertThat(event.lat()).isEqualTo(37.5);
        assertThat(event.lon()).isEqualTo(126.5);
        assertThat(event.airportIcao()).isEqualTo("RKSI");
        assertThat(event.details().get("airport_match_km").asDouble()).isEqualTo(3.2);

        EventView lost = reader.find(query("SIGNAL_LOST", null, null, null, null, 10)).getFirst();
        assertThat(lost.callsign()).isNull();
        assertThat(lost.lat()).isNull();
        assertThat(lost.airportIcao()).isNull();
        assertThat(lost.details()).isNull();
    }

    @Test
    void 각_조건으로_거른다() {
        assertThat(types(query("TAKEOFF", null, null, null, null, 10)))
                .containsExactly("TAKEOFF", "TAKEOFF");
        assertThat(types(query(null, "71be02", null, null, null, 10)))
                .containsExactly("EMERGENCY_SQUAWK", "SIGNAL_LOST");
        assertThat(types(query(null, null, "RKSI", null, null, 10)))
                .containsExactly("LANDING", "TAKEOFF");
    }

    @Test
    void 조건은_AND로_합치고_구간은_양끝을_포함한다() {
        assertThat(types(query("TAKEOFF", null, "RKSI", null, null, 10)))
                .containsExactly("TAKEOFF");
        assertThat(
                        reader
                                .find(query(null, null, null, DAY + 2_000L, DAY + 4_000L, 10))
                                .stream()
                                .map(EventView::tsEventMs))
                .containsExactly(DAY + 4_000, DAY + 3_000, DAY + 2_000);
    }

    @Test
    void limit만큼만_최신부터_돌려준다() {
        assertThat(reader.find(query(null, null, null, null, null, 2)))
                .extracting(EventView::tsEventMs)
                .containsExactly(DAY + 5_000, DAY + 4_000);
    }

    @Test
    void 맞는_이벤트가_없으면_빈_목록이다() {
        assertThat(reader.find(query("RAPID_DESCENT", null, null, null, null, 10))).isEmpty();
    }

    @Test
    void 조회에_실패하면_EventStoreUnavailableException이다() throws Exception {
        var broken = new MysqlEventReader(mapper(dataSource("missing_database")));

        assertThatThrownBy(() -> broken.find(query(null, null, null, null, null, 10)))
                .isInstanceOf(EventStoreUnavailableException.class);
    }

    private static List<String> types(EventQuery query) {
        return reader.find(query).stream().map(EventView::type).toList();
    }
}
