package org.teamerum.api.auth.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class RefreshTokenRepositoryIT {

    private static final long NOW = 1_000_000L;
    private static final long EXPIRES = NOW + 604_800_000L;
    private static final String FAMILY = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER_FAMILY = "22222222-2222-2222-2222-222222222222";
    private static final String HASH = "a".repeat(64);

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static RefreshTokenRepository repository;
    long userId;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource();
        jdbc = new JdbcTemplate(dataSource);
        repository = new RefreshTokenRepository(mapper(dataSource));
    }

    private static DataSource dataSource() {
        String url =
                "jdbc:mysql://"
                        + MYSQL.getHost()
                        + ":"
                        + MYSQL.getMappedPort(3306)
                        + "/scope1090_data?connectionTimeZone=UTC&connectTimeout=2000";
        return new DriverManagerDataSource(url, "root", MYSQL.getPassword());
    }

    private static RefreshTokenMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/RefreshTokenMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(RefreshTokenMapper.class);
    }

    @BeforeEach
    void seed() {
        jdbc.execute("DELETE FROM scope1090_auth.users");
        jdbc.update(
                "INSERT INTO scope1090_auth.users (email, password_hash, display_name, role, created_ms)"
                        + " VALUES ('a@example.com', 'hash', '이름', 'USER', 1)");
        userId = jdbc.queryForObject("SELECT id FROM scope1090_auth.users", Long.class);
    }

    @Test
    void 저장한_토큰을_해시로_조회한다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        var row = repository.findByHash(HASH).orElseThrow();

        assertThat(row.id()).isPositive();
        assertThat(row.userId()).isEqualTo(userId);
        assertThat(row.tokenHash()).isEqualTo(HASH);
        assertThat(row.familyId()).isEqualTo(FAMILY);
        assertThat(row.createdMs()).isEqualTo(NOW);
        assertThat(row.expiresMs()).isEqualTo(EXPIRES);
        assertThat(row.usedMs()).isNull();
        assertThat(row.revokedMs()).isNull();
        assertThat(repository.findByHash("b".repeat(64))).isEmpty();
    }

    @Test
    void 잠그고_조회해도_같은_행을_돌려준다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        assertThat(repository.findByHashForUpdate(HASH)).isEqualTo(repository.findByHash(HASH));
        assertThat(repository.findByHashForUpdate("b".repeat(64))).isEmpty();
    }

    @Test
    void 같은_해시를_두_번_저장하면_중복_예외가_난다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        assertThatThrownBy(() -> repository.insert(userId, HASH, FAMILY, NOW, EXPIRES))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void 처음_사용하면_성공하고_사용_시각을_기록하며_두_번째는_실패한다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        assertThat(repository.consume(HASH, NOW + 10)).isTrue();
        assertThat(repository.consume(HASH, NOW + 20)).isFalse();
        assertThat(repository.findByHash(HASH).orElseThrow().usedMs()).isEqualTo(NOW + 10);
    }

    @Test
    void 만료_시각이_되면_사용할_수_없다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        assertThat(repository.consume(HASH, EXPIRES)).isFalse();
        assertThat(repository.consume(HASH, EXPIRES - 1)).isTrue();
    }

    @Test
    void 폐기된_토큰은_사용할_수_없다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);
        repository.revokeFamily(FAMILY, NOW + 5);

        assertThat(repository.consume(HASH, NOW + 10)).isFalse();
    }

    @Test
    void 없는_토큰은_사용할_수_없다() {
        assertThat(repository.consume("c".repeat(64), NOW)).isFalse();
    }

    @Test
    void 같은_토큰을_동시에_사용하면_한_번만_성공한다() throws Exception {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);
        int threads = 8;
        var ready = new CountDownLatch(threads);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(threads);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<Boolean> task =
                    () -> {
                        ready.countDown();
                        start.await();
                        return repository.consume(HASH, NOW + 10);
                    };
            results.add(pool.submit(task));
        }
        ready.await();
        start.countDown();
        long successes = 0;
        for (var result : results) {
            if (result.get()) {
                successes++;
            }
        }
        pool.shutdown();

        assertThat(successes).isEqualTo(1);
    }

    @Test
    void 가족_단위로_폐기하면_다른_가족은_그대로다() {
        repository.insert(userId, "1".repeat(64), FAMILY, NOW, EXPIRES);
        repository.insert(userId, "2".repeat(64), FAMILY, NOW, EXPIRES);
        repository.insert(userId, "3".repeat(64), OTHER_FAMILY, NOW, EXPIRES);
        repository.consume("1".repeat(64), NOW + 1);

        int revoked = repository.revokeFamily(FAMILY, NOW + 10);

        assertThat(revoked).isEqualTo(2);
        assertThat(repository.findByHash("1".repeat(64)).orElseThrow().revokedMs())
                .isEqualTo(NOW + 10);
        assertThat(repository.findByHash("2".repeat(64)).orElseThrow().revokedMs())
                .isEqualTo(NOW + 10);
        assertThat(repository.findByHash("3".repeat(64)).orElseThrow().revokedMs()).isNull();
        assertThat(repository.revokeFamily(FAMILY, NOW + 20)).isZero();
    }

    @Test
    void 사용자를_삭제하면_토큰도_함께_삭제된다() {
        repository.insert(userId, HASH, FAMILY, NOW, EXPIRES);

        jdbc.update("DELETE FROM scope1090_auth.users WHERE id = ?", userId);

        assertThat(repository.findByHash(HASH)).isEmpty();
    }
}
