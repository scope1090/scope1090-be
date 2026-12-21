package org.teamerum.api.auth.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
class AgentUsageRepositoryIT {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 21);

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static AgentUsageRepository repository;

    long userA;
    long userB;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource();
        jdbc = new JdbcTemplate(dataSource);
        repository = new AgentUsageRepository(mapper(dataSource));
    }

    private static DataSource dataSource() {
        String url =
                "jdbc:mysql://"
                        + MYSQL.getHost()
                        + ":"
                        + MYSQL.getMappedPort(3306)
                        + "/scope1090_auth?connectionTimeZone=UTC&connectTimeout=2000";
        return new DriverManagerDataSource(url, "root", MYSQL.getPassword());
    }

    private static AgentUsageMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/AgentUsageMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(AgentUsageMapper.class);
    }

    @BeforeEach
    void clean() {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        userA = user("a@example.com");
        userB = user("b@example.com");
    }

    private long user(String email) {
        jdbc.update(
                "INSERT INTO scope1090_auth.users (email, password_hash, display_name, role,"
                        + " created_ms) VALUES (?, 'hash', 'name', 'USER', 1000)",
                email);
        return jdbc.queryForObject(
                "SELECT id FROM scope1090_auth.users WHERE email = ?", Long.class, email);
    }

    private int count(long userId, LocalDate day) {
        return jdbc.queryForObject(
                "SELECT call_count FROM scope1090_auth.agent_usage"
                        + " WHERE user_id = ? AND usage_day = ?",
                Integer.class,
                userId,
                day);
    }

    @Test
    void 한도까지만_소비하고_넘으면_거절한다() {
        assertThat(repository.tryConsume(userA, DAY, 3)).isTrue();
        assertThat(repository.tryConsume(userA, DAY, 3)).isTrue();
        assertThat(repository.tryConsume(userA, DAY, 3)).isTrue();

        assertThat(repository.tryConsume(userA, DAY, 3)).isFalse();
        assertThat(count(userA, DAY)).isEqualTo(3);
    }

    @Test
    void 날짜가_바뀌면_새로_센다() {
        repository.tryConsume(userA, DAY, 1);
        assertThat(repository.tryConsume(userA, DAY, 1)).isFalse();

        assertThat(repository.tryConsume(userA, DAY.plusDays(1), 1)).isTrue();
    }

    @Test
    void 사용자별로_따로_센다() {
        repository.tryConsume(userA, DAY, 1);

        assertThat(repository.tryConsume(userA, DAY, 1)).isFalse();
        assertThat(repository.tryConsume(userB, DAY, 1)).isTrue();
    }

    @Test
    void 한도가_0이면_항상_거절한다() {
        assertThat(repository.tryConsume(userA, DAY, 0)).isFalse();
    }

    @Test
    void release하면_한_건을_돌려받아_다시_소비할_수_있다() {
        repository.tryConsume(userA, DAY, 1);

        repository.release(userA, DAY);

        assertThat(count(userA, DAY)).isZero();
        assertThat(repository.tryConsume(userA, DAY, 1)).isTrue();
    }

    @Test
    void 소비한_적_없거나_0이면_release해도_음수가_되지_않는다() {
        repository.release(userA, DAY);
        repository.tryConsume(userA, DAY, 5);
        repository.release(userA, DAY);
        repository.release(userA, DAY);

        assertThat(count(userA, DAY)).isZero();
    }

    @Test
    void 동시에_호출해도_한도를_넘기지_않는다() throws Exception {
        int threads = 16;
        int limit = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(
                    pool.submit(() -> {
                        start.await();
                        return repository.tryConsume(userA, DAY, limit);
                    }));
        }
        start.countDown();
        int granted = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                granted++;
            }
        }
        pool.shutdown();

        assertThat(granted).isEqualTo(limit);
        assertThat(count(userA, DAY)).isEqualTo(limit);
    }
}
