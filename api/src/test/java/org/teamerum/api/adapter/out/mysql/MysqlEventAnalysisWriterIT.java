package org.teamerum.api.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.teamerum.api.event.AnalysisStatus;
import org.teamerum.api.event.EventAnalysis;
import org.teamerum.api.port.AnalysisSaveResult;
import org.teamerum.api.port.AnalysisStoreUnavailableException;
import org.teamerum.common.Json;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;

@Testcontainers
class MysqlEventAnalysisWriterIT {

    private static final long TS = 1_797_206_400_000L;
    private static final String EVENT_ID = "EMERGENCY_SQUAWK:71be02:" + TS;

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static MysqlEventAnalysisWriter writer;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource("scope1090_data");
        jdbc = new JdbcTemplate(dataSource);
        writer = new MysqlEventAnalysisWriter(mapper(dataSource));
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

    private static EventAnalysisMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/EventAnalysisMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(EventAnalysisMapper.class);
    }

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM event_analyses");
        jdbc.execute("DELETE FROM flight_events");
        insertEvent(EVENT_ID, "EMERGENCY_SQUAWK", "71be02");
        insertEvent("RAPID_DESCENT:71be01:" + TS, "RAPID_DESCENT", "71be01");
        insertEvent("SIGNAL_LOST:71be03:" + TS, "SIGNAL_LOST", "71be03");
    }

    private static void insertEvent(String eventId, String type, String icao24) {
        jdbc.update(
                "INSERT INTO flight_events (event_id, type, icao24, ts_event_ms) VALUES (?, ?, ?, ?)",
                eventId,
                type,
                icao24,
                TS);
    }

    private static EventAnalysis analysis(
            String eventId,
            String summary,
            AnalysisStatus status,
            Integer tokensIn,
            Integer tokensOut) {
        JsonNode claims =
                Json.mapper()
                        .readTree(
                                "[{\"field\":\"squawk\",\"value\":\"7700\",\"source_call_id\":\"call_1\"},"
                                        + "{\"field\":\"alt_baro_ft\",\"value\":12000,\"source_call_id\":\"call_2\"}]");
        return new EventAnalysis(
                eventId, summary, claims, "claude-haiku-5-5", tokensIn, tokensOut, status, TS + 10);
    }

    private static List<Map<String, Object>> rows() {
        return jdbc.queryForList("SELECT * FROM event_analyses");
    }

    @Test
    void 분석을_저장하고_모든_컬럼을_그대로_읽을_수_있다() {
        EventAnalysis saved = analysis(EVENT_ID, "비상 스퀘크 발령", AnalysisStatus.OK, 1200, 300);

        assertThat(writer.save(saved)).isEqualTo(AnalysisSaveResult.SAVED);

        Map<String, Object> row = rows().getFirst();
        assertThat(row.get("event_id")).isEqualTo(EVENT_ID);
        assertThat(row.get("summary")).isEqualTo("비상 스퀘크 발령");
        assertThat(row.get("model")).isEqualTo("claude-haiku-5-5");
        assertThat(row.get("tokens_in")).isEqualTo(1200);
        assertThat(row.get("tokens_out")).isEqualTo(300);
        assertThat(row.get("status")).isEqualTo("OK");
        assertThat(row.get("created_ms")).isEqualTo(TS + 10);
        assertThat(Json.mapper().readTree((String) row.get("claims"))).isEqualTo(saved.claims());
    }

    @Test
    void 같은_이벤트를_다시_저장하면_ALREADY_EXISTS이고_기존_행은_그대로다() {
        writer.save(analysis(EVENT_ID, "처음 요약", AnalysisStatus.OK, 10, 20));

        AnalysisSaveResult second =
                writer.save(analysis(EVENT_ID, "다른 요약", AnalysisStatus.ERROR, null, null));

        assertThat(second).isEqualTo(AnalysisSaveResult.ALREADY_EXISTS);
        assertThat(rows()).hasSize(1);
        assertThat(rows().getFirst().get("summary")).isEqualTo("처음 요약");
        assertThat(rows().getFirst().get("status")).isEqualTo("OK");
    }

    @Test
    void 이벤트가_아직_없으면_EVENT_NOT_FOUND이고_저장되지_않는다() {
        AnalysisSaveResult result =
                writer.save(analysis("TAKEOFF:none:" + TS, "요약", AnalysisStatus.OK, 1, 1));

        assertThat(result).isEqualTo(AnalysisSaveResult.EVENT_NOT_FOUND);
        assertThat(rows()).isEmpty();
    }

    @Test
    void 세_가지_status를_모두_저장하고_토큰_수가_없어도_저장된다() {
        assertThat(writer.save(analysis(EVENT_ID, "요약", AnalysisStatus.OK, 5, 6)))
                .isEqualTo(AnalysisSaveResult.SAVED);
        assertThat(
                        writer.save(
                                analysis(
                                        "RAPID_DESCENT:71be01:" + TS,
                                        "폐기",
                                        AnalysisStatus.REJECTED,
                                        7,
                                        8)))
                .isEqualTo(AnalysisSaveResult.SAVED);
        assertThat(
                        writer.save(
                                analysis(
                                        "SIGNAL_LOST:71be03:" + TS,
                                        "오류",
                                        AnalysisStatus.ERROR,
                                        null,
                                        null)))
                .isEqualTo(AnalysisSaveResult.SAVED);

        List<Object> statuses = rows().stream().map(r -> r.get("status")).toList();
        assertThat(statuses).containsExactlyInAnyOrder("OK", "REJECTED", "ERROR");
        Map<String, Object> error =
                jdbc.queryForMap(
                        "SELECT tokens_in, tokens_out FROM event_analyses WHERE status = 'ERROR'");
        assertThat(error.get("tokens_in")).isNull();
        assertThat(error.get("tokens_out")).isNull();
    }

    @Test
    void 이벤트를_지우면_분석도_함께_지워진다() {
        writer.save(analysis(EVENT_ID, "요약", AnalysisStatus.OK, 1, 1));

        jdbc.update("DELETE FROM flight_events WHERE event_id = ?", EVENT_ID);

        assertThat(rows()).isEmpty();
    }

    @Test
    void 저장에_실패하면_AnalysisStoreUnavailableException이다() throws Exception {
        var broken = new MysqlEventAnalysisWriter(mapper(dataSource("missing_database")));

        assertThatThrownBy(() -> broken.save(analysis(EVENT_ID, "요약", AnalysisStatus.OK, 1, 1)))
                .isInstanceOf(AnalysisStoreUnavailableException.class);
    }
}
