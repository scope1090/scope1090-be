package org.teamerum.api.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.common.geo.Bbox;

class CellIndexTest {

    @Test
    void 셀_번호는_스펙_공식을_따른다() {
        assertThat(CellIndex.cellOf(-90, -180)).isZero();
        assertThat(CellIndex.cellOf(37.5, 126.5)).isEqualTo(63L * 180 + 153);
    }

    @Test
    void 경계값_위도_90_경도_180도_마지막_셀에_들어간다() {
        assertThat(CellIndex.cellOf(90, 180)).isEqualTo(89L * 180 + 179);
    }

    @Test
    void bbox가_걸치는_셀을_모두_돌려준다() {
        List<Long> cells = CellIndex.cellsOf(new Bbox(33, 124, 39, 132));

        assertThat(cells).hasSize(4 * 5);
        assertThat(cells).contains(CellIndex.cellOf(37.5, 126.5));
    }

    @Test
    void 날짜변경선을_넘는_bbox는_두_구간의_셀을_돌려준다() {
        List<Long> cells = CellIndex.cellsOf(new Bbox(0, 178, 1, -178));

        assertThat(cells)
                .containsExactlyInAnyOrder(
                        CellIndex.cellOf(0, 179),
                        CellIndex.cellOf(0, -179),
                        CellIndex.cellOf(0, -178));
    }

    @Test
    void 항공기가_다른_셀로_옮겨가면_이전_셀에서는_빠진다() {
        CellIndex cells = new CellIndex();
        var before = TestStates.at("71be01", 1_000, 37.5, 126.5, null);
        var after = TestStates.at("71be01", 2_000, 10.5, 20.5, null);
        cells.put(null, before);
        cells.put(before, after);

        assertThat(cells.idsIn(new Bbox(33, 124, 39, 132))).isEmpty();
        assertThat(cells.idsIn(new Bbox(9, 19, 11, 21))).containsExactly("71be01");

        cells.remove(after);
        assertThat(cells.idsIn(new Bbox(9, 19, 11, 21))).isEmpty();
    }
}
