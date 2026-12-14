package org.teamerum.sink.adapter.out.mysql;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.teamerum.common.model.AircraftState;
import org.teamerum.sink.port.TrackPointWriter;

@Component
public class MysqlTrackPointWriter implements TrackPointWriter {

    private static final String INSERT =
            "INSERT INTO track_points (icao24, ts_event_ms, ts_ingest_ms, lat, lon, alt_baro_ft,"
                    + " alt_geom_ft, gs_kt, track_deg, vrate_fpm, on_ground, squawk, callsign,"
                    + " phase, flags, source, sig_type, late)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                    + " ON DUPLICATE KEY UPDATE icao24=icao24";

    private final JdbcTemplate jdbc;

    public MysqlTrackPointWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void write(List<AircraftState> states) {
        if (states.isEmpty()) {
            return;
        }
        jdbc.batchUpdate(
                INSERT,
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement statement, int index)
                            throws SQLException {
                        bind(statement, states.get(index));
                    }

                    @Override
                    public int getBatchSize() {
                        return states.size();
                    }
                });
    }

    private static void bind(PreparedStatement statement, AircraftState state) throws SQLException {
        statement.setString(1, state.icao24());
        statement.setLong(2, state.tsEventMs());
        statement.setLong(3, state.tsIngestMs());
        statement.setDouble(4, state.lat());
        statement.setDouble(5, state.lon());
        statement.setObject(6, state.altBaroFt(), Types.INTEGER);
        statement.setObject(7, state.altGeomFt(), Types.INTEGER);
        statement.setObject(8, state.gsKt(), Types.DOUBLE);
        statement.setObject(9, state.trackDeg(), Types.DOUBLE);
        statement.setObject(10, state.vrateFpm(), Types.INTEGER);
        statement.setObject(11, state.onGround(), Types.BOOLEAN);
        statement.setString(12, state.squawk());
        statement.setString(13, state.callsign());
        statement.setString(14, state.phase().name());
        statement.setString(15, flags(state));
        statement.setString(16, state.source());
        statement.setString(17, state.sigType());
        statement.setBoolean(18, Boolean.TRUE.equals(state.late()));
    }

    private static String flags(AircraftState state) {
        if (state.flags().isEmpty()) {
            return null;
        }
        return state.flags().stream().map(Enum::name).collect(Collectors.joining(","));
    }
}
