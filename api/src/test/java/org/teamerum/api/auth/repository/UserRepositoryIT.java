package org.teamerum.api.auth.repository;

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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers
class UserRepositoryIT {

    @Container
    static final MySQLContainer MYSQL =
            new MySQLContainer("mysql:8.0")
                    .withUsername("root")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath("../infra/mysql/init/01_schema.sql"),
                            "/docker-entrypoint-initdb.d/01_schema.sql");

    static JdbcTemplate jdbc;
    static UserRepository repository;

    @BeforeAll
    static void connect() throws Exception {
        DataSource dataSource = dataSource();
        jdbc = new JdbcTemplate(dataSource);
        repository = new UserRepository(mapper(dataSource));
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

    private static UserMapper mapper(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mapper/UserMapper.xml"));
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        factory.setConfiguration(configuration);
        return new SqlSessionTemplate(factory.getObject()).getMapper(UserMapper.class);
    }

    @BeforeEach
    void clean() {
        jdbc.execute("DELETE FROM scope1090_auth.users");
    }

    @Test
    void 저장한_사용자를_이메일과_id로_조회한다() {
        var saved = repository.insert("a@example.com", "hash-1", "정소현", "USER", 1_000L);

        assertThat(saved.id()).isPositive();
        assertThat(saved.email()).isEqualTo("a@example.com");
        assertThat(saved.passwordHash()).isEqualTo("hash-1");
        assertThat(saved.displayName()).isEqualTo("정소현");
        assertThat(saved.role()).isEqualTo("USER");
        assertThat(saved.createdMs()).isEqualTo(1_000L);
        assertThat(repository.findByEmail("a@example.com")).contains(saved);
        assertThat(repository.findById(saved.id())).contains(saved);
    }

    @Test
    void 없는_사용자는_빈_값을_돌려준다() {
        assertThat(repository.findByEmail("none@example.com")).isEmpty();
        assertThat(repository.findById(999_999L)).isEmpty();
    }

    @Test
    void 같은_이메일로_다시_저장하면_중복_예외가_난다() {
        repository.insert("a@example.com", "hash-1", "첫째", "USER", 1_000L);

        assertThatThrownBy(() -> repository.insert("a@example.com", "hash-2", "둘째", "USER", 2_000L))
                .isInstanceOf(DuplicateEmailException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scope1090_auth.users", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void 대소문자만_다른_이메일도_중복으로_본다() {
        repository.insert("a@example.com", "hash-1", "첫째", "USER", 1_000L);

        assertThatThrownBy(() -> repository.insert("A@Example.com", "hash-2", "둘째", "USER", 2_000L))
                .isInstanceOf(DuplicateEmailException.class);
    }

    @Test
    void 표시_이름만_바꾸고_다른_필드는_그대로_둔다() {
        var saved = repository.insert("a@example.com", "hash-1", "정소현", "USER", 1_000L);

        assertThat(repository.updateDisplayName(saved.id(), "새 이름")).isTrue();

        var updated = repository.findById(saved.id()).orElseThrow();
        assertThat(updated.displayName()).isEqualTo("새 이름");
        assertThat(updated.email()).isEqualTo("a@example.com");
        assertThat(updated.passwordHash()).isEqualTo("hash-1");
        assertThat(updated.role()).isEqualTo("USER");
        assertThat(updated.createdMs()).isEqualTo(1_000L);
    }

    @Test
    void 없는_사용자의_수정과_삭제는_false다() {
        assertThat(repository.updateDisplayName(999_999L, "이름")).isFalse();
        assertThat(repository.deleteById(999_999L)).isFalse();
    }

    @Test
    void 삭제한_사용자는_조회되지_않고_같은_이메일로_다시_저장할_수_있다() {
        var saved = repository.insert("a@example.com", "hash-1", "정소현", "USER", 1_000L);

        assertThat(repository.deleteById(saved.id())).isTrue();

        assertThat(repository.findById(saved.id())).isEmpty();
        assertThat(repository.insert("a@example.com", "hash-2", "다시", "USER", 2_000L).id())
                .isNotEqualTo(saved.id());
    }
}
