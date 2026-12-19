package org.teamerum.api.adapter.out.mysql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.teamerum.api.port.TrackStoreUnavailableException;
import org.teamerum.api.track.TrackPoint;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class MysqlTrackReaderIT {

    private static final long DAY = 1_797_206_400_000L;

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static MysqlTrackReader reader;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource("scope1090_data");
        jdbc = new JdbcTemplate(dataSource);
        reader = new MysqlTrackReader(mapper(dataSource));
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

    private static TrackPointMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/TrackPointMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(TrackPointMapper.class);
    }

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE TABLE track_points");
        insert("71be01", DAY + 3_000, 37.3, 126.3, "12000", "250.5", "90.1", 1);
        insert("71be01", DAY + 1_000, 37.1, 126.1, "NULL", "NULL", "NULL", 0);
        insert("71be01", DAY + 2_000, 37.2, 126.2, "11000", "NULL", "NULL", 0);
        insert("71be01", DAY + 9_000, 38.0, 127.0, "NULL", "NULL", "NULL", 0);
        insert("71be02", DAY + 1_500, 10.0, 20.0, "NULL", "NULL", "NULL", 0);
    }

    private static void insert(
            String icao24,
            long ts,
            double lat,
            double lon,
            String alt,
            String gs,
            String track,
            int late) {
        jdbc.execute(
                "INSERT INTO track_points (icao24, ts_event_ms, ts_ingest_ms, lat, lon,"
                        + " alt_baro_ft, gs_kt, track_deg, source, late) VALUES ('"
                        + icao24
                        + "', "
                        + ts
                        + ", "
                        + ts
                        + ", "
                        + lat
                        + ", "
                        + lon
                        + ", "
                        + alt
                        + ", "
                        + gs
                        + ", "
                        + track
                        + ", 'adsb_fi', "
                        + late
                        + ")");
    }

    @Test
    void 항공기와_구간에_맞는_점을_시간순으로_late를_포함해_돌려준다() {
        var points = reader.find("71be01", DAY + 1_000, DAY + 3_000);

        assertThat(points)
                .containsExactly(
                        new TrackPoint(DAY + 1_000, 37.1, 126.1, null, null, null),
                        new TrackPoint(DAY + 2_000, 37.2, 126.2, 11000, null, null),
                        new TrackPoint(DAY + 3_000, 37.3, 126.3, 12000, 250.5, 90.1));
    }

    @Test
    void 구간_밖이거나_다른_항공기의_점은_포함하지_않는다() {
        assertThat(reader.find("71be01", DAY + 4_000, DAY + 8_000)).isEmpty();
        assertThat(reader.find("71be03", DAY, DAY + 10_000)).isEmpty();
    }

    @Test
    void 조회에_실패하면_TrackStoreUnavailableException이다() throws Exception {
        var broken = new MysqlTrackReader(mapper(dataSource("missing_database")));

        assertThatThrownBy(() -> broken.find("71be01", 0, 1))
                .isInstanceOf(TrackStoreUnavailableException.class);
    }
}
