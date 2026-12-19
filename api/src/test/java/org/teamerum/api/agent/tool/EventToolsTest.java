package org.teamerum.api.agent.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.teamerum.api.TestStates;
import org.teamerum.api.event.EventQuery;
import org.teamerum.api.event.EventView;
import org.teamerum.api.live.LiveIndex;
import org.teamerum.api.port.EventReader;
import org.teamerum.api.port.EventStoreUnavailableException;

class EventToolsTest {

    private final LiveIndex index = new LiveIndex(Clock.systemUTC());
    private final FakeReader reader = new FakeReader();
    private final EventTools tools = new EventTools(index, reader);

    @Test
    void 이벤트와_기준_시각을_돌려준다() {
        ready();
        reader.events = List.of(event("e2", 2_000), event("e1", 1_000));

        var result = tools.getEvents("call_1", "RAPID_DESCENT", "71be01", "RKSI", 0L, 5_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(result.callId()).isEqualTo("call_1");
        assertThat(result.data().streamNowMs()).isEqualTo(10_000L);
        assertThat(result.data().count()).isEqualTo(2);
        assertThat(result.data().events())
                .extracting(EventView::eventId)
                .containsExactly("e2", "e1");
    }

    @Test
    void 조건과_50건_상한을_조회에_넘긴다() {
        ready();
        reader.events = List.of(event("e1", 1_000));

        tools.getEvents("call_1", "RAPID_DESCENT", "71be01", "RKSI", 1_000L, 5_000L);

        assertThat(reader.queries)
                .containsExactly(
                        new EventQuery("RAPID_DESCENT", "71be01", "RKSI", 1_000L, 5_000L, 50));
    }

    @Test
    void 선택_조건은_비워도_된다() {
        ready();
        reader.events = List.of(event("e1", 1_000));

        var result = tools.getEvents("call_1", null, null, null, 1_000L, 5_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.OK);
        assertThat(reader.queries)
                .containsExactly(new EventQuery(null, null, null, 1_000L, 5_000L, 50));
    }

    @Test
    void 이벤트가_없으면_no_data이다() {
        ready();

        var result = tools.getEvents("call_1", null, null, null, 1_000L, 5_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.NO_DATA);
        assertThat(result.data()).isNull();
    }

    @Test
    void 입력이_잘못되면_invalid_input이고_조회하지_않는다() {
        ready();

        assertThat(tools.getEvents("call_1", "NOPE", null, null, 1_000L, 5_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getEvents("call_2", null, "XYZ", null, 1_000L, 5_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getEvents("call_3", null, null, "rksi", 1_000L, 5_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getEvents("call_4", null, null, null, 0L, 90_000_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(tools.getEvents("call_5", null, null, null, null, 5_000L).status())
                .isEqualTo(ToolStatus.INVALID_INPUT);
        assertThat(reader.queries).isEmpty();
    }

    @Test
    void 인덱스가_준비되지_않았으면_unavailable이다() {
        var result = tools.getEvents("call_1", null, null, null, 1_000L, 5_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    @Test
    void 저장소_장애면_unavailable이다() {
        ready();
        reader.failing = true;

        var result = tools.getEvents("call_1", null, null, null, 1_000L, 5_000L);

        assertThat(result.status()).isEqualTo(ToolStatus.UNAVAILABLE);
    }

    private void ready() {
        index.apply(TestStates.state("71be01", 10_000));
        index.markReady();
    }

    private static EventView event(String id, long tsEventMs) {
        return new EventView(
                id, "RAPID_DESCENT", "71be01", "KAL1", tsEventMs, null, null, null, null);
    }

    private static final class FakeReader implements EventReader {

        final List<EventQuery> queries = new ArrayList<>();
        List<EventView> events = List.of();
        boolean failing;

        @Override
        public List<EventView> find(EventQuery query) {
            if (failing) {
                throw new EventStoreUnavailableException(new RuntimeException("down"));
            }
            queries.add(query);
            return events;
        }
    }
}
