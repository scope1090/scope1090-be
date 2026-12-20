package org.teamerum.api.agent.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GoldenCaseLoaderTest {

    private static final String FULL =
            """
            cases:
              - id: area-count
                category: area
                question: "위도 37~38, 경도 126~127 안에 항공기가 몇 대 있어?"
                expected_tools:
                  - name: get_aircraft_in_area
                    args: {min_lat: 37.0, max_lat: 38.0}
                expected_values:
                  - {field: count, value: 3}
                  - {field: callsign, value: KAL123}
                  - {field: stale, value: false}
                tolerance: 0.5
            """;

    @Test
    void 모든_항목을_읽는다() {
        List<GoldenCase> cases = GoldenCaseLoader.load(FULL);

        assertThat(cases).hasSize(1);
        GoldenCase golden = cases.get(0);
        assertThat(golden.id()).isEqualTo("area-count");
        assertThat(golden.category()).isEqualTo("area");
        assertThat(golden.question()).contains("몇 대");
        assertThat(golden.expectedTools()).hasSize(1);
        assertThat(golden.expectedTools().get(0).name()).isEqualTo("get_aircraft_in_area");
        assertThat(golden.expectedTools().get(0).args())
                .containsEntry("min_lat", 37.0)
                .containsEntry("max_lat", 38.0);
        assertThat(golden.expectedValues())
                .extracting(GoldenCase.ExpectedValue::field)
                .containsExactly("count", "callsign", "stale");
        assertThat(golden.expectedValues().get(0).value()).isEqualTo(3);
        assertThat(golden.expectedValues().get(1).value()).isEqualTo("KAL123");
        assertThat(golden.expectedValues().get(2).value()).isEqualTo(false);
        assertThat(golden.tolerance()).isEqualTo(0.5);
    }

    @Test
    void 선택_항목이_없으면_기본값을_쓴다() {
        List<GoldenCase> cases =
                GoldenCaseLoader.load(
                        """
                        cases:
                          - id: no-data
                            question: "없는 항공기"
                        """);

        GoldenCase golden = cases.get(0);
        assertThat(golden.category()).isEmpty();
        assertThat(golden.expectedTools()).isEmpty();
        assertThat(golden.expectedValues()).isEmpty();
        assertThat(golden.tolerance()).isZero();
    }

    @Test
    void 도구의_args가_없으면_빈_맵이다() {
        List<GoldenCase> cases =
                GoldenCaseLoader.load(
                        """
                        cases:
                          - id: a
                            question: "q"
                            expected_tools:
                              - name: search_aircraft
                        """);

        assertThat(cases.get(0).expectedTools().get(0).args()).isEmpty();
    }

    @Test
    void 파일에서도_읽는다(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("golden.yaml");
        Files.writeString(file, FULL, StandardCharsets.UTF_8);

        assertThat(GoldenCaseLoader.load(file)).hasSize(1);
    }

    @Test
    void cases가_없으면_예외다() {
        assertThatThrownBy(() -> GoldenCaseLoader.load("other: 1"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("cases");
        assertThatThrownBy(() -> GoldenCaseLoader.load(""))
                .isInstanceOf(GoldenFormatException.class);
    }

    @Test
    void id와_question은_필수다() {
        assertThatThrownBy(() -> GoldenCaseLoader.load("cases:\n  - question: \"q\"\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("cases[0].id");
        assertThatThrownBy(() -> GoldenCaseLoader.load("cases:\n  - id: a\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("cases[0].question");
    }

    @Test
    void id가_중복되면_예외다() {
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - {id: a, question: q}\n  - {id: a, question: r}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("cases[1]")
                .hasMessageContaining("중복");
    }

    @Test
    void 도구_항목에_name이_없으면_예외다() {
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - id: a\n    question: q\n"
                                        + "    expected_tools:\n      - args: {x: 1}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("expected_tools")
                .hasMessageContaining("name");
    }

    @Test
    void 기대값의_field와_value가_올바르지_않으면_예외다() {
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - id: a\n    question: q\n"
                                        + "    expected_values:\n      - {value: 1}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("field");
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - id: a\n    question: q\n"
                                        + "    expected_values:\n      - {field: x}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("value");
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - id: a\n    question: q\n"
                                        + "    expected_values:\n      - {field: x, value: [1]}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("value");
    }

    @Test
    void tolerance가_음수이거나_숫자가_아니면_예외다() {
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load("cases:\n  - {id: a, question: q, tolerance: -1}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("tolerance");
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load("cases:\n  - {id: a, question: q, tolerance: abc}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("tolerance");
    }

    @Test
    void 목록_자리에_다른_타입이_오면_예외다() {
        assertThatThrownBy(() ->
                        GoldenCaseLoader.load(
                                "cases:\n  - {id: a, question: q, expected_tools: x}\n"))
                .isInstanceOf(GoldenFormatException.class)
                .hasMessageContaining("expected_tools");
    }
}
